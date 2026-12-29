package co.prestalab.loans.service;

import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.catalog.api.EquipmentSnapshot;
import co.prestalab.loans.domain.LoanStateMachine;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.domain.ServiceCalendar;
import co.prestalab.loans.dto.LoanResponse;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.exception.InsufficientUnitsException;
import co.prestalab.loans.exception.InvalidLoanTransitionException;
import co.prestalab.loans.exception.LoanNotFoundException;
import co.prestalab.loans.exception.LoanNotStartedException;
import co.prestalab.loans.exception.ServiceNotStartedException;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.shared.config.PrestaLabProperties;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.security.AuthenticatedUser;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registrar la entrega de un prestamo aprobado (HU-05b, RN-05b.1 a RN-05b.6).
 *
 * <p>{@link #deliver} es una sola transaccion con el mismo orden de bloqueo que la aprobacion (loans, luego equipment
 * por {@code id}): bloquea el prestamo ({@code FOR UPDATE}), comprueba estado, plazo, inicio y horario, bloquea los
 * equipos y comprueba que su total vigente cubra lo prestado, y persiste con {@code UPDATE ... WHERE status = APROBADO
 * AND version = ?} mediante {@link LoanTransitionService}. Una segunda entrega simultanea espera al bloqueo, lee el
 * prestamo ya ENTREGADO y responde 409 {@code LOAN_NOT_APPROVED}. La entrega no mueve unidades: un ENTREGADO sigue
 * reteniendolas (RN-05b.4). La fecha fin efectiva ({@code GREATEST(end_date, DATE(delivered_at))}) la genera MySQL.
 */
@Service
public class LoanDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(LoanDeliveryService.class);

    private final LoanRepository loans;
    private final LoanItemRepository loanItems;
    private final LoanTransitionService transitions;
    private final EquipmentCatalogService catalog;
    private final LoanService loanService;
    private final ServiceCalendar calendar;
    private final Clock clock;

    public LoanDeliveryService(LoanRepository loans, LoanItemRepository loanItems, LoanTransitionService transitions,
            EquipmentCatalogService catalog, LoanService loanService, PrestaLabProperties properties, Clock clock) {
        this.loans = loans;
        this.loanItems = loanItems;
        this.transitions = transitions;
        this.catalog = catalog;
        this.loanService = loanService;
        this.calendar = new ServiceCalendar(properties.serviceHours().start(), properties.serviceHours().end());
        this.clock = clock;
    }

    /**
     * APROBADO a ENTREGADO: registra cuando y quien (RN-05b.2). Las comprobaciones van en este orden: estado (y plazo
     * vigente), dia de inicio, horario de servicio y unidades.
     *
     * @throws LoanNotFoundException no existe
     * @throws InvalidLoanTransitionException no esta APROBADO o su plazo de recogida ya vencio ({@code LOAN_NOT_APPROVED})
     * @throws LoanNotStartedException hoy es anterior al dia de inicio
     * @throws ServiceNotStartedException fuera de 8:00 AM a 5:00 PM (ambas incluidas)
     * @throws InsufficientUnitsException el total vigente de algun equipo no cubre la cantidad prestada
     * @throws co.prestalab.shared.exception.ConcurrentModificationException otra operacion cambio el prestamo
     */
    @Transactional
    public LoanResponse deliver(Long loanId, AuthenticatedUser actor) {
        Loan loan = loans.findActiveByIdForUpdate(loanId).orElseThrow(LoanNotFoundException::new);
        // H-01: la hora se lee despues del bloqueo.
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        LoanStatus from = loan.getStatus();
        // Un APROBADO con el plazo vencido ya no retiene unidades: se trata como cerrado aunque el job no haya corrido (A-12).
        if (!LoanStateMachine.isValid(from, LoanStatus.ENTREGADO) || !now.isBefore(loan.getPickupDeadline())) {
            log.info("loan_delivery_rejected loanId={} reason=LOAN_NOT_APPROVED status={}", loanId, from);
            throw new InvalidLoanTransitionException(ErrorCode.LOAN_NOT_APPROVED);
        }
        if (now.toLocalDate().isBefore(loan.getStartDate())) {
            log.info("loan_delivery_rejected loanId={} reason=LOAN_NOT_STARTED", loanId);
            throw new LoanNotStartedException();
        }
        if (!calendar.isWithinServiceHours(now.toLocalTime())) {
            log.info("loan_delivery_rejected loanId={} reason=SERVICE_NOT_STARTED", loanId);
            throw new ServiceNotStartedException();
        }

        List<LoanItem> items = loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(loanId));
        requireTotalsCoverQuantities(loanId, items);

        loan.deliver(actor.id(), now);
        transitions.commitTransition(loan, from, actor.id(), now);

        log.info("loan_delivered loanId={} delivererId={}", loanId, actor.id());
        return loanService.findById(loanId, actor);
    }

    /** RN-05b.6: el total vigente (con los equipos bloqueados en orden de id) debe cubrir la cantidad prestada. */
    private void requireTotalsCoverQuantities(Long loanId, List<LoanItem> items) {
        Set<Long> ids = new TreeSet<>();
        items.forEach(item -> ids.add(item.getEquipmentId()));
        Map<Long, EquipmentSnapshot> locked = new LinkedHashMap<>();
        catalog.lockForUpdate(ids).forEach(snapshot -> locked.put(snapshot.id(), snapshot));
        List<InsufficientUnitsException.Shortage> shortages = new ArrayList<>();
        for (LoanItem item : items) {
            EquipmentSnapshot equipment = locked.get(item.getEquipmentId());
            int total = equipment == null ? 0 : equipment.totalUnits();
            if (item.getQuantity() > total) {
                shortages.add(new InsufficientUnitsException.Shortage(item.getEquipmentId(),
                        equipment == null ? null : equipment.name(), item.getQuantity(), total));
            }
        }
        if (!shortages.isEmpty()) {
            log.info("loan_delivery_rejected loanId={} reason=INSUFFICIENT_UNITS equipments={}", loanId,
                    shortages.stream().map(InsufficientUnitsException.Shortage::equipmentId).toList());
            throw new InsufficientUnitsException(shortages);
        }
    }
}
