package co.prestalab.loans.service;

import co.prestalab.auth.api.StudentLockSnapshot;
import co.prestalab.auth.api.UserDirectoryService;
import co.prestalab.auth.api.UserSummaryView;
import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.catalog.api.EquipmentSnapshot;
import co.prestalab.catalog.api.EquipmentSummaryView;
import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.dto.LoanEligibilityResponse;
import co.prestalab.loans.dto.LoanItemRequest;
import co.prestalab.loans.dto.LoanItemResponse;
import co.prestalab.loans.dto.LoanRequest;
import co.prestalab.loans.dto.LoanResponse;
import co.prestalab.loans.dto.LoanReturnLineResponse;
import co.prestalab.loans.dto.LoanStatusHistoryResponse;
import co.prestalab.loans.dto.LoanSummaryItemResponse;
import co.prestalab.loans.dto.LoanSummaryResponse;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.entity.LoanStatusHistory;
import co.prestalab.loans.exception.EquipmentUnavailableException;
import co.prestalab.loans.exception.InsufficientUnitsException;
import co.prestalab.loans.exception.LoanLimitReachedException;
import co.prestalab.loans.exception.LoanNotFoundException;
import co.prestalab.loans.exception.OverdueLoanPendingException;
import co.prestalab.loans.mapper.LoanMapper;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanItemReturnRepository;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.loans.repository.LoanStatusHistoryRepository;
import co.prestalab.shared.dto.PageResponse;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.UnauthorizedException;
import co.prestalab.shared.exception.ValidationException;
import co.prestalab.shared.security.AuthenticatedUser;
import co.prestalab.shared.security.Role;
import co.prestalab.shared.web.SortWhitelist;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Solicitud y consulta de prestamos del estudiante (HU-04). Una solicitud nace SOLICITADO y no retiene unidades: la
 * competencia por las ultimas unidades se resuelve al aprobar (RN-04.5). Aprobar y rechazar estan en
 * {@link LoanDecisionService}; entregar, devolver y cancelar llegan con sus historias.
 *
 * <p>{@link #create} es una sola transaccion (READ COMMITTED del pool) con el orden de bloqueo users, equipment por
 * {@code id}: bloquea la fila del estudiante (serializa sus envios para que no superen el limite de 3), valida el
 * limite y el bloqueo por un VENCIDO sin devolver, bloquea los equipos con {@code FOR SHARE} (no se cruza con una baja
 * o edicion simultanea, RN-02b.4), comprueba la disponibilidad y crea prestamo, items y la primera fila de historial
 * juntos: o se registra todo o nada (RN-04.4). El mapeo a {@code *Response} ocurre dentro de la transaccion.
 */
@Service
@RequiredArgsConstructor
public class LoanService {

    /** Orden permitido de "Mis préstamos" (ADR 0001, 4.2). */
    static final Set<String> MINE_SORTABLE = Set.of("createdAt", "startDate");
    /** Orden permitido de la bandeja del encargado (ADR 0001, 4.2). */
    static final Set<String> INBOX_SORTABLE = Set.of("startDate", "createdAt");
    static final String DUPLICATE_EQUIPMENT_MESSAGE = "Cada equipo solo puede aparecer una vez";

    private static final Logger log = LoggerFactory.getLogger(LoanService.class);

    private final LoanRepository loans;
    private final LoanItemRepository loanItems;
    private final LoanItemReturnRepository itemReturns;
    private final LoanStatusHistoryRepository history;
    private final LoanTransitionService transitions;
    private final UserDirectoryService users;
    private final EquipmentCatalogService catalog;
    private final EquipmentUsageService usage;
    private final LoanMapper mapper;
    private final Clock clock;

    /**
     * Crea la solicitud del estudiante autenticado (RN-04.1 a RN-04.8).
     *
     * @throws ValidationException equipos repetidos o inicio anterior a hoy (el controlador ya valida el rango)
     * @throws UnauthorizedException {@code SESSION_INVALIDATED}: la cuenta se dio de baja mientras esperaba el bloqueo
     * @throws LoanLimitReachedException ya tiene 3 prestamos en curso
     * @throws OverdueLoanPendingException tiene un prestamo VENCIDO sin devolver
     * @throws EquipmentUnavailableException un equipo esta en MANTENIMIENTO, dado de baja o no existe
     * @throws InsufficientUnitsException algun equipo no tiene unidades suficientes en el rango (items[] por equipo)
     */
    @Transactional
    public LoanResponse create(LoanRequest request, Long studentId) {
        requireNoDuplicateEquipment(request.items());

        StudentLockSnapshot student = users.lockStudentForUpdate(studentId);
        // H-01: la hora se lee despues de obtener el bloqueo, para no operar con un instante atrasado por la espera.
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        if (request.startDate().isBefore(today)) {
            throw new ValidationException("startDate", "La fecha de inicio no puede ser anterior a hoy");
        }
        if (!student.active()) {
            log.info("loan_create_rejected studentId={} reason=SESSION_INVALIDATED", studentId);
            throw new UnauthorizedException(ErrorCode.SESSION_INVALIDATED);
        }
        if (loans.countInProgress(studentId, today, now) >= Loan.MAX_IN_PROGRESS) {
            log.info("loan_create_rejected studentId={} reason=LOAN_LIMIT_REACHED", studentId);
            throw new LoanLimitReachedException();
        }
        if (loans.countOverdueUnreturned(studentId, today) > 0) {
            log.info("loan_create_rejected studentId={} reason=OVERDUE_LOAN_PENDING", studentId);
            throw new OverdueLoanPendingException();
        }

        Map<Long, EquipmentSnapshot> locked = lockEquipment(request.items());
        requireAvailability(request, locked);

        Loan loan = loans.save(Loan.request(studentId, request.startDate(), request.endDate()));
        List<LoanItem> items = loanItems.saveAll(request.items().stream()
                .map(item -> LoanItem.of(loan, item.equipmentId(), item.quantity())).toList());
        LoanStatusHistory created = transitions.recordCreation(loan, studentId, now);

        log.info("loan_created loanId={} studentId={} items={} startDate={} endDate={}", loan.getId(), studentId,
                items.size(), loan.getStartDate(), loan.getEndDate());
        Map<Long, EquipmentSummaryView> summaries = new LinkedHashMap<>();
        locked.values().forEach(snapshot -> summaries.put(snapshot.id(),
                new EquipmentSummaryView(snapshot.id(), snapshot.inventoryCode(), snapshot.name())));
        return mapper.toResponse(loan, student.fullName(), toItemResponses(items, summaries, Collections.emptyMap()),
                List.of(mapper.toHistory(created, student.fullName())));
    }

    /**
     * "Mis préstamos": los del titular, por fecha de creacion descendente salvo que se pida otro orden permitido
     * ({@code createdAt} o {@code startDate}); el {@code id} desempata. Items y nombres de toda la pagina se leen en
     * bloque (sin N+1). Muestra el estado guardado.
     *
     * @throws ValidationException el orden pedido no esta permitido
     */
    @Transactional(readOnly = true)
    public PageResponse<LoanSummaryResponse> findMine(Long studentId, LoanStatus status, Pageable pageable) {
        SortWhitelist.require(pageable, MINE_SORTABLE);
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : Sort.by(Sort.Direction.DESC, "createdAt");
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                sort.and(Sort.by(Sort.Direction.DESC, "id")));
        Page<Loan> page = loans.findMine(studentId, status, ordered);
        if (page.isEmpty()) {
            return new PageResponse<>(List.of(), page.getNumber(), page.getSize(), page.getTotalElements(),
                    page.getTotalPages());
        }
        List<Long> loanIds = page.getContent().stream().map(Loan::getId).toList();
        Map<Long, List<LoanItem>> itemsByLoan = groupByLoan(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(loanIds));
        Map<Long, EquipmentSummaryView> equipment = catalog.findSummaries(itemsByLoan.values().stream()
                .flatMap(Collection::stream).map(LoanItem::getEquipmentId).collect(Collectors.toSet()));
        Map<Long, UserSummaryView> owners = users.findSummaries(List.of(studentId));
        String requester = nameOf(owners, studentId);
        return PageResponse.from(page, loan -> mapper.toSummary(loan, requester,
                itemsByLoan.getOrDefault(loan.getId(), List.of()).stream()
                        .map(item -> mapper.toSummaryItem(item, equipmentName(equipment, item.getEquipmentId())))
                        .toList()));
    }

    /**
     * Bandeja de ENCARGADO y ADMIN (HU-05a): los prestamos en {@code status} (por defecto SOLICITADO), con rango opcional
     * sobre la fecha de inicio. Orden permitido: {@code startDate} (por defecto, ascendente) y {@code createdAt}; el
     * {@code id} desempata. Una SOLICITADO con el inicio ya pasado no se lista: ya no se puede aprobar (A-12). Items,
     * nombres de equipos y de titulares de toda la pagina se leen en bloque (sin N+1).
     *
     * @throws ValidationException el orden pedido no esta permitido o {@code to} es anterior a {@code from}
     */
    @Transactional(readOnly = true)
    public PageResponse<LoanSummaryResponse> findInbox(LoanStatus status, LocalDate from, LocalDate to,
            Pageable pageable) {
        SortWhitelist.require(pageable, INBOX_SORTABLE);
        if (from != null && to != null && to.isBefore(from)) {
            throw new ValidationException("to", "La fecha fin no puede ser anterior a la fecha inicio");
        }
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : Sort.by(Sort.Direction.ASC, "startDate");
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                sort.and(Sort.by(Sort.Direction.ASC, "id")));
        LoanStatus shown = status == null ? LoanStatus.SOLICITADO : status;
        Page<Loan> page = loans.findInbox(shown, from, to, LocalDate.now(clock), ordered);
        if (page.isEmpty()) {
            return new PageResponse<>(List.of(), page.getNumber(), page.getSize(), page.getTotalElements(),
                    page.getTotalPages());
        }
        List<Long> loanIds = page.getContent().stream().map(Loan::getId).toList();
        Map<Long, List<LoanItem>> itemsByLoan = groupByLoan(
                loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(loanIds));
        Map<Long, EquipmentSummaryView> equipment = catalog.findSummaries(itemsByLoan.values().stream()
                .flatMap(Collection::stream).map(LoanItem::getEquipmentId).collect(Collectors.toSet()));
        Map<Long, UserSummaryView> owners = users.findSummaries(
                page.getContent().stream().map(Loan::getStudentId).collect(Collectors.toSet()));
        return PageResponse.from(page, loan -> mapper.toSummary(loan, nameOf(owners, loan.getStudentId()),
                itemsByLoan.getOrDefault(loan.getId(), List.of()).stream()
                        .map(item -> mapper.toSummaryItem(item, equipmentName(equipment, item.getEquipmentId())))
                        .toList()));
    }

    /**
     * Detalle de un prestamo con sus items e historial. Un ESTUDIANTE que pide un prestamo ajeno recibe el mismo 404 que
     * si no existiera (no se revela); ENCARGADO y ADMIN ven cualquiera.
     *
     * @throws LoanNotFoundException no existe o, para un ESTUDIANTE, es de otro titular
     */
    @Transactional(readOnly = true)
    public LoanResponse findById(Long loanId, AuthenticatedUser caller) {
        Loan loan = loans.findByIdAndDeletedAtIsNull(loanId).orElseThrow(LoanNotFoundException::new);
        if (caller.role() == Role.ESTUDIANTE && !loan.getStudentId().equals(caller.id())) {
            log.info("loan_detail_hidden loanId={} callerId={}", loanId, caller.id());
            throw new LoanNotFoundException();
        }
        List<LoanItem> items = loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(loanId));
        List<LoanStatusHistory> entries = history.findByLoanIdAndDeletedAtIsNullOrderByChangedAtAscIdAsc(loanId);

        Set<Long> userIds = new LinkedHashSet<>();
        userIds.add(loan.getStudentId());
        entries.stream().map(LoanStatusHistory::getChangedBy).filter(Objects::nonNull).forEach(userIds::add);
        Map<Long, UserSummaryView> people = users.findSummaries(userIds);
        Map<Long, EquipmentSummaryView> equipment = catalog.findSummaries(
                items.stream().map(LoanItem::getEquipmentId).toList());

        List<LoanStatusHistoryResponse> timeline = entries.stream()
                .map(entry -> mapper.toHistory(entry, entry.getChangedBy() == null ? null
                        : nameOf(people, entry.getChangedBy())))
                .toList();
        return mapper.toResponse(loan, nameOf(people, loan.getStudentId()), toItemResponses(items, equipment, returnsByItem(loan, items)),
                timeline);
    }

    /** Cupo del estudiante: prestamos en curso frente al limite y si tiene un VENCIDO sin devolver. */
    @Transactional(readOnly = true)
    public LoanEligibilityResponse eligibility(Long studentId) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        int inProgress = Math.toIntExact(loans.countInProgress(studentId, today, now));
        boolean overdue = loans.countOverdueUnreturned(studentId, today) > 0;
        return new LoanEligibilityResponse(inProgress, Loan.MAX_IN_PROGRESS, overdue);
    }

    // ---------------------------------------------------------------- reglas de la solicitud

    private static void requireNoDuplicateEquipment(List<LoanItemRequest> items) {
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            if (!seen.add(items.get(i).equipmentId())) {
                throw new ValidationException("items[" + i + "].equipmentId", DUPLICATE_EQUIPMENT_MESSAGE);
            }
        }
    }

    /** Bloquea los equipos en orden de id; uno ausente (baja o inexistente) o en MANTENIMIENTO no se puede pedir. */
    private Map<Long, EquipmentSnapshot> lockEquipment(List<LoanItemRequest> items) {
        Set<Long> ids = new TreeSet<>();
        items.forEach(item -> ids.add(item.equipmentId()));
        Map<Long, EquipmentSnapshot> locked = new LinkedHashMap<>();
        catalog.lockForShare(ids).forEach(snapshot -> locked.put(snapshot.id(), snapshot));
        for (Long id : ids) {
            EquipmentSnapshot snapshot = locked.get(id);
            if (snapshot == null || !snapshot.requestable()) {
                log.info("loan_create_rejected reason=EQUIPMENT_UNAVAILABLE equipmentId={}", id);
                throw new EquipmentUnavailableException();
            }
        }
        return locked;
    }

    /** Disponible = total - retenidas en el rango (RN-04.3); si algun equipo no alcanza no se registra ninguna parte. */
    private void requireAvailability(LoanRequest request, Map<Long, EquipmentSnapshot> locked) {
        Map<Long, Integer> retained = usage.retainedUnits(locked.keySet(), request.startDate(), request.endDate());
        List<InsufficientUnitsException.Shortage> shortages = new ArrayList<>();
        for (LoanItemRequest item : request.items()) {
            EquipmentSnapshot equipment = locked.get(item.equipmentId());
            int available = Math.max(equipment.totalUnits() - retained.getOrDefault(item.equipmentId(), 0), 0);
            if (item.quantity() > available) {
                shortages.add(new InsufficientUnitsException.Shortage(equipment.id(), equipment.name(),
                        item.quantity(), available));
            }
        }
        if (!shortages.isEmpty()) {
            log.info("loan_create_rejected reason=INSUFFICIENT_UNITS equipments={}",
                    shortages.stream().map(InsufficientUnitsException.Shortage::equipmentId).toList());
            throw new InsufficientUnitsException(shortages);
        }
    }

    // ---------------------------------------------------------------- lectura

    private List<LoanItemResponse> toItemResponses(List<LoanItem> items, Map<Long, EquipmentSummaryView> equipment,
            Map<Long, List<LoanReturnLineResponse>> returns) {
        return items.stream().map(item -> {
            EquipmentSummaryView summary = equipment.get(item.getEquipmentId());
            return mapper.toItem(item, summary == null ? "" : summary.name(),
                    summary == null ? "" : summary.inventoryCode(), returns.getOrDefault(item.getId(), List.of()));
        }).toList();
    }

    /**
     * Resultado de la devolucion de todos los items en una sola consulta (sin N+1). Solo un DEVUELTO tiene lineas: se
     * escriben en la misma transaccion que lo pasa a ese estado; los demas no consultan.
     */
    private Map<Long, List<LoanReturnLineResponse>> returnsByItem(Loan loan, List<LoanItem> items) {
        if (loan.getStatus() != LoanStatus.DEVUELTO || items.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, List<LoanReturnLineResponse>> grouped = new LinkedHashMap<>();
        itemReturns.findByLoanItemIdInAndDeletedAtIsNullOrderByLoanItemIdAscConditionAscIdAsc(
                items.stream().map(LoanItem::getId).toList())
                .forEach(line -> grouped.computeIfAbsent(line.getLoanItemId(), id -> new ArrayList<>())
                        .add(mapper.toReturnLine(line)));
        return grouped;
    }

    private static Map<Long, List<LoanItem>> groupByLoan(List<LoanItem> items) {
        Map<Long, List<LoanItem>> grouped = new LinkedHashMap<>();
        items.forEach(item -> grouped.computeIfAbsent(item.getLoanId(), id -> new ArrayList<>()).add(item));
        return grouped;
    }

    private static String equipmentName(Map<Long, EquipmentSummaryView> equipment, Long id) {
        EquipmentSummaryView summary = equipment.get(id);
        return summary == null ? "" : summary.name();
    }

    private static String nameOf(Map<Long, UserSummaryView> people, Long id) {
        UserSummaryView person = people.get(id);
        return person == null ? "" : person.fullName();
    }
}
