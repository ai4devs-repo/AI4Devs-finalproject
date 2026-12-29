package co.prestalab.loans.service;

import co.prestalab.loans.domain.LoanStateMachine;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.domain.ReturnCondition;
import co.prestalab.loans.dto.LoanReturnItemRequest;
import co.prestalab.loans.dto.LoanReturnLineRequest;
import co.prestalab.loans.dto.LoanReturnRequest;
import co.prestalab.loans.dto.LoanReturnResponse;
import co.prestalab.loans.dto.LoanSummaryResponse;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.entity.LoanItemReturn;
import co.prestalab.loans.exception.InvalidLoanTransitionException;
import co.prestalab.loans.exception.LoanNotFoundException;
import co.prestalab.loans.mapper.LoanMapper;
import co.prestalab.loans.repository.AffectedLoanRepository;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanItemReturnRepository;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.auth.api.UserDirectoryService;
import co.prestalab.auth.api.UserSummaryView;
import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.catalog.api.EquipmentSummaryView;
import co.prestalab.shared.exception.BadRequestException;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.FieldErrorDetail;
import co.prestalab.shared.exception.ValidationException;
import co.prestalab.shared.security.AuthenticatedUser;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registrar la devolucion de un prestamo ENTREGADO o VENCIDO (HU-05c, RN-05c.1 a RN-05c.6).
 *
 * <p>{@link #registerReturn} es una sola transaccion: valida la forma de las lineas (sin tocar la base), bloquea el
 * prestamo ({@code FOR UPDATE}), comprueba que este ENTREGADO o VENCIDO, que cada equipo del cuerpo sea del prestamo y
 * que la suma de unidades por equipo iguale lo prestado (devolucion completa, sin parcial), inserta las lineas de
 * {@code loan_item_returns} y pasa el prestamo a DEVUELTO con {@code UPDATE ... WHERE status = ? AND version = ?} mediante
 * {@link LoanTransitionService}. La retencion de unidades termina sola: la disponibilidad solo cuenta APROBADO,
 * ENTREGADO y VENCIDO, asi que un DEVUELTO ya no retiene (RN-05c.4). Una segunda devolucion simultanea espera al
 * bloqueo, lee el prestamo ya DEVUELTO y responde 409 {@code LOAN_NOT_DELIVERED}.
 *
 * <p>PLAB-22 (RN-05d): las unidades DANADO o PERDIDO se restan del total del equipo en la misma transaccion, despues de
 * bloquear el prestamo (orden de bloqueo users, loans, equipment). Luego se calculan los prestamos APROBADO afectados:
 * los de plazo de recogida vigente que piden, de algun equipo reducido, mas unidades que su nuevo total (C-4: cada
 * prestamo por separado). El aviso solo informa: no se guarda ni se rechaza nada (RN-05d.4).
 */
@Service
@RequiredArgsConstructor
public class LoanReturnService {

    static final String DUPLICATE_EQUIPMENT_MESSAGE = "Cada equipo solo puede aparecer una vez";
    static final String DUPLICATE_CONDITION_MESSAGE = "Cada condición solo puede aparecer una vez";
    static final String FOREIGN_EQUIPMENT_MESSAGE = "El equipo no pertenece al préstamo";

    private static final Logger log = LoggerFactory.getLogger(LoanReturnService.class);

    private final LoanRepository loans;
    private final LoanItemRepository loanItems;
    private final LoanItemReturnRepository itemReturns;
    private final LoanTransitionService transitions;
    private final LoanService loanService;
    private final EquipmentCatalogService catalog;
    private final UserDirectoryService users;
    private final AffectedLoanRepository affectedLoans;
    private final LoanMapper mapper;
    private final Clock clock;

    /**
     * ENTREGADO o VENCIDO a DEVUELTO: registra cuando y quien (RN-05c.5) y el estado de cada unidad.
     *
     * @throws ValidationException equipo o condicion repetidos, o equipo que no es del prestamo
     * @throws LoanNotFoundException no existe
     * @throws InvalidLoanTransitionException no esta ENTREGADO ni VENCIDO ({@code LOAN_NOT_DELIVERED})
     * @throws BadRequestException {@code RETURN_QUANTITIES_MISMATCH}: la suma de algun equipo no iguala lo prestado
     *     o falta algun equipo del prestamo
     * @throws co.prestalab.shared.exception.ConcurrentModificationException otra operacion cambio el prestamo
     */
    @Transactional
    public LoanReturnResponse registerReturn(Long loanId, LoanReturnRequest request, AuthenticatedUser actor) {
        requireNoDuplicates(request.items());

        Loan loan = loans.findActiveByIdForUpdate(loanId).orElseThrow(LoanNotFoundException::new);
        // H-01: la hora se lee despues del bloqueo.
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        LoanStatus from = loan.getStatus();
        if (!LoanStateMachine.isValid(from, LoanStatus.DEVUELTO)) {
            log.info("loan_return_rejected loanId={} reason=LOAN_NOT_DELIVERED status={}", loanId, from);
            throw new InvalidLoanTransitionException(ErrorCode.LOAN_NOT_DELIVERED);
        }

        List<LoanItem> items = loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(loanId));
        requireCompleteReturn(loanId, items, request.items());

        Map<Long, LoanReturnItemRequest> byEquipment = new LinkedHashMap<>();
        request.items().forEach(item -> byEquipment.put(item.equipmentId(), item));
        List<LoanItemReturn> lines = new ArrayList<>();
        for (LoanItem item : items) {
            for (LoanReturnLineRequest line : byEquipment.get(item.getEquipmentId()).lines()) {
                lines.add(LoanItemReturn.of(item, line.condition(), line.quantity(), line.notes()));
            }
        }
        itemReturns.saveAll(lines);

        loan.registerReturn(actor.id(), now);
        transitions.commitTransition(loan, from, actor.id(), now);

        Map<Long, Integer> reduced = reducedUnits(request.items());
        List<LoanSummaryResponse> affected = List.of();
        if (!reduced.isEmpty()) {
            Map<Long, Integer> totals = catalog.decreaseTotalUnits(reduced);
            affected = findAffected(totals, now);
            log.info("loan_return_inventory_reduced loanId={} equipmentCount={} affectedLoans={}", loanId,
                    reduced.size(), affected.size());
        }

        log.info("loan_returned loanId={} receiverId={} lines={}", loanId, actor.id(), lines.size());
        return new LoanReturnResponse(loanService.findById(loanId, actor), affected);
    }

    /** Unidades DANADO o PERDIDO por equipo, ordenadas por id (RN-05d.2). Vacio si ninguna reduce el inventario. */
    private static Map<Long, Integer> reducedUnits(List<LoanReturnItemRequest> requested) {
        Map<Long, Integer> reduced = new TreeMap<>();
        for (LoanReturnItemRequest item : requested) {
            for (LoanReturnLineRequest line : item.lines()) {
                if (line.condition().reducesInventory()) {
                    reduced.merge(item.equipmentId(), line.quantity(), Integer::sum);
                }
            }
        }
        return reduced;
    }

    /** RN-05d.4 y C-4: APROBADO vigentes que piden, de un equipo reducido, mas unidades que su nuevo total. */
    private List<LoanSummaryResponse> findAffected(Map<Long, Integer> totals, LocalDateTime now) {
        Set<Long> loanIds = new TreeSet<>();
        for (AffectedLoanRepository.ApprovedRequestRow row : affectedLoans.findApprovedRequests(totals.keySet(), now)) {
            Integer total = totals.get(row.getEquipmentId());
            if (total != null && row.getQuantity() > total) {
                loanIds.add(row.getLoanId());
            }
        }
        if (loanIds.isEmpty()) {
            return List.of();
        }
        List<Loan> affected = loans.findAllById(loanIds).stream()
                .sorted(Comparator.comparing(Loan::getStartDate).thenComparing(Loan::getId)).toList();
        Map<Long, List<LoanItem>> itemsByLoan = loanItems
                .findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(loanIds).stream()
                .collect(Collectors.groupingBy(LoanItem::getLoanId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, EquipmentSummaryView> equipment = catalog.findSummaries(itemsByLoan.values().stream()
                .flatMap(List::stream).map(LoanItem::getEquipmentId).collect(Collectors.toSet()));
        Map<Long, UserSummaryView> owners = users.findSummaries(
                affected.stream().map(Loan::getStudentId).collect(Collectors.toSet()));
        return affected.stream().map(loan -> mapper.toSummary(loan,
                owners.containsKey(loan.getStudentId()) ? owners.get(loan.getStudentId()).fullName() : "",
                itemsByLoan.getOrDefault(loan.getId(), List.of()).stream()
                        .map(item -> mapper.toSummaryItem(item, equipment.containsKey(item.getEquipmentId())
                                ? equipment.get(item.getEquipmentId()).name() : ""))
                        .toList()))
                .toList();
    }

    /** Equipo o condicion repetidos: error de forma que no necesita leer nada de la base. */
    private static void requireNoDuplicates(List<LoanReturnItemRequest> requested) {
        List<FieldErrorDetail> errors = new ArrayList<>();
        Set<Long> equipment = new HashSet<>();
        for (int i = 0; i < requested.size(); i++) {
            LoanReturnItemRequest item = requested.get(i);
            if (!equipment.add(item.equipmentId())) {
                errors.add(new FieldErrorDetail("items[" + i + "].equipmentId", DUPLICATE_EQUIPMENT_MESSAGE));
            }
            Set<ReturnCondition> conditions = EnumSet.noneOf(ReturnCondition.class);
            for (int j = 0; j < item.lines().size(); j++) {
                if (!conditions.add(item.lines().get(j).condition())) {
                    errors.add(new FieldErrorDetail("items[" + i + "].lines[" + j + "].condition",
                            DUPLICATE_CONDITION_MESSAGE));
                }
            }
        }
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
    }

    /**
     * RN-05c.2: cada equipo del cuerpo es del prestamo y, por cada equipo del prestamo, la suma de las lineas iguala
     * las unidades prestadas. Un equipo del prestamo ausente del cuerpo suma 0 y no coincide.
     */
    private static void requireCompleteReturn(Long loanId, List<LoanItem> items, List<LoanReturnItemRequest> requested) {
        Set<Long> loanEquipment = new HashSet<>();
        items.forEach(item -> loanEquipment.add(item.getEquipmentId()));
        List<FieldErrorDetail> foreign = new ArrayList<>();
        for (int i = 0; i < requested.size(); i++) {
            if (!loanEquipment.contains(requested.get(i).equipmentId())) {
                foreign.add(new FieldErrorDetail("items[" + i + "].equipmentId", FOREIGN_EQUIPMENT_MESSAGE));
            }
        }
        if (!foreign.isEmpty()) {
            log.info("loan_return_rejected loanId={} reason=FOREIGN_EQUIPMENT", loanId);
            throw new ValidationException(foreign);
        }
        Map<Long, Integer> returned = new LinkedHashMap<>();
        for (LoanReturnItemRequest item : requested) {
            returned.put(item.equipmentId(),
                    item.lines().stream().mapToInt(LoanReturnLineRequest::quantity).sum());
        }
        for (LoanItem item : items) {
            if (returned.getOrDefault(item.getEquipmentId(), 0) != item.getQuantity()) {
                log.info("loan_return_rejected loanId={} reason=RETURN_QUANTITIES_MISMATCH equipmentId={}", loanId,
                        item.getEquipmentId());
                throw new BadRequestException(ErrorCode.RETURN_QUANTITIES_MISMATCH);
            }
        }
    }
}
