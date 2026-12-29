package co.prestalab.loans.service;

import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.catalog.api.EquipmentSnapshot;
import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.loans.domain.ClosureReason;
import co.prestalab.loans.domain.LoanStateMachine;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.domain.PickupDeadlinePolicy;
import co.prestalab.loans.domain.RetentionRange;
import co.prestalab.loans.domain.ServiceCalendar;
import co.prestalab.loans.dto.LoanRejectionRequest;
import co.prestalab.loans.dto.LoanResponse;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.exception.EquipmentUnavailableException;
import co.prestalab.loans.exception.InsufficientUnitsException;
import co.prestalab.loans.exception.InvalidLoanTransitionException;
import co.prestalab.loans.exception.LoanAlreadyEndedException;
import co.prestalab.loans.exception.LoanAlreadyStartedException;
import co.prestalab.loans.exception.LoanNotFoundException;
import co.prestalab.loans.exception.OutsideApprovalHoursException;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.shared.config.PrestaLabProperties;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.ValidationException;
import co.prestalab.shared.security.AuthenticatedUser;
import java.time.Clock;
import java.time.LocalDate;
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
 * Aprobar o rechazar solicitudes (HU-05a). La aprobacion es el unico punto que retiene unidades (RN-04.5), asi que aqui
 * se resuelve la competencia por la ultima unidad.
 *
 * <p>{@link #approve} es una sola transaccion (READ COMMITTED del pool) con el orden de bloqueo loans, equipment por
 * {@code id}: bloquea la fila del prestamo ({@code FOR UPDATE}), comprueba estado, fechas y horario, bloquea los
 * equipos ({@code FOR UPDATE}, en orden de id: dos aprobaciones sobre los mismos equipos se serializan sin
 * interbloqueo), calcula la disponibilidad del rango efectivo que tendria la solicitud al aprobarse ahora (PA-28) con
 * una lectura nueva bajo ese bloqueo, y persiste la transicion con {@code UPDATE ... WHERE status = SOLICITADO} mediante
 * {@link LoanTransitionService}. La segunda aprobacion por la ultima unidad espera al bloqueo, ve la retencion de la
 * primera y responde 409 {@code INSUFFICIENT_UNITS}.
 *
 * <p>Las horas salen siempre del {@link Clock} inyectado; el horario y el plazo de recogida, de
 * {@link ServiceCalendar} y {@link PickupDeadlinePolicy}.
 */
@Service
public class LoanDecisionService {

    private static final Logger log = LoggerFactory.getLogger(LoanDecisionService.class);

    private final LoanRepository loans;
    private final LoanItemRepository loanItems;
    private final LoanTransitionService transitions;
    private final EquipmentCatalogService catalog;
    private final EquipmentUsageService usage;
    private final LoanService loanService;
    private final PickupDeadlinePolicy pickupPolicy;
    private final Clock clock;

    public LoanDecisionService(LoanRepository loans, LoanItemRepository loanItems, LoanTransitionService transitions,
            EquipmentCatalogService catalog, EquipmentUsageService usage, LoanService loanService,
            PrestaLabProperties properties, Clock clock) {
        this.loans = loans;
        this.loanItems = loanItems;
        this.transitions = transitions;
        this.catalog = catalog;
        this.usage = usage;
        this.loanService = loanService;
        this.pickupPolicy = new PickupDeadlinePolicy(
                new ServiceCalendar(properties.serviceHours().start(), properties.serviceHours().end()));
        this.clock = clock;
    }

    /**
     * Aprueba una SOLICITADO (RN-05a.1 a RN-05a.4, RN-05a.7, RN-05a.8, RN-05a.10, RN-05a.12): queda APROBADO con quien
     * y cuando, y con su plazo de recogida; sus unidades quedan retenidas.
     *
     * @throws LoanNotFoundException no existe
     * @throws InvalidLoanTransitionException no esta SOLICITADO ({@code LOAN_NOT_PENDING})
     * @throws LoanAlreadyEndedException la fecha fin ya paso
     * @throws LoanAlreadyStartedException el inicio ya paso y la fecha fin no
     * @throws OutsideApprovalHoursException fuera de 8:00 AM a 5:00 PM (ambas incluidas)
     * @throws EquipmentUnavailableException algun equipo esta en MANTENIMIENTO o ya no existe
     * @throws InsufficientUnitsException algun equipo no tiene unidades libres en el rango efectivo (items[] por equipo)
     * @throws co.prestalab.shared.exception.ConcurrentModificationException otra operacion cambio el prestamo
     */
    @Transactional
    public LoanResponse approve(Long loanId, AuthenticatedUser actor) {
        Loan loan = loans.findActiveByIdForUpdate(loanId).orElseThrow(LoanNotFoundException::new);
        // H-01: la hora se lee despues del bloqueo.
        LocalDateTime instant = LocalDateTime.now(clock);
        LocalDateTime now = instant.truncatedTo(ChronoUnit.SECONDS);
        LocalDate today = now.toLocalDate();
        LoanStatus from = loan.getStatus();
        if (!LoanStateMachine.isValid(from, LoanStatus.APROBADO)) {
            log.info("loan_approve_rejected loanId={} reason=LOAN_NOT_PENDING status={}", loanId, from);
            throw new InvalidLoanTransitionException(ErrorCode.LOAN_NOT_PENDING);
        }
        if (loan.getEndDate().isBefore(today)) {
            log.info("loan_approve_rejected loanId={} reason=LOAN_ALREADY_ENDED", loanId);
            throw new LoanAlreadyEndedException();
        }
        if (loan.getStartDate().isBefore(today)) {
            log.info("loan_approve_rejected loanId={} reason=LOAN_ALREADY_STARTED", loanId);
            throw new LoanAlreadyStartedException();
        }
        if (!pickupPolicy.calendar().isWithinServiceHours(instant.toLocalTime())) {
            log.info("loan_approve_rejected loanId={} reason=OUTSIDE_APPROVAL_HOURS", loanId);
            throw new OutsideApprovalHoursException();
        }

        List<LoanItem> items = loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(loanId));
        Map<Long, EquipmentSnapshot> locked = lockEquipment(loanId, items);
        LocalDateTime deadline = pickupPolicy.deadline(loan.getStartDate(), loan.getEndDate(), now);
        RetentionRange range = RetentionRange.approved(loan.getStartDate(), loan.getEndDate(), deadline);
        requireAvailability(loanId, items, locked, range);

        loan.approve(actor.id(), now, deadline);
        transitions.commitTransition(loan, from, actor.id(), now);

        log.info("loan_approved loanId={} approverId={} pickupDeadline={} retainedFrom={} retainedTo={}", loanId,
                actor.id(), deadline, range.start(), range.end());
        return loanService.findById(loanId, actor);
    }

    /**
     * Rechaza una SOLICITADO con motivo de 10 a 250 caracteres (RN-05a.1, RN-05a.2, RN-05a.5). Un APROBADO no se rechaza
     * a mano (RN-05a.1). Una SOLICITADO cuyo dia de inicio ya paso tampoco: la lectura ya la trata como cerrada y la
     * revision de las 00:05 la rechaza con "Sin resolver a tiempo" ({@code chk_loans_closure_timing}, A-12), asi que
     * responde {@code LOAN_NOT_PENDING} (conflicto abierto con RN-05a.8, que la historia permite rechazar).
     *
     * @throws ValidationException el motivo no tiene entre 10 y 250 caracteres (sin contar los espacios de los extremos)
     * @throws LoanNotFoundException no existe
     * @throws InvalidLoanTransitionException no esta SOLICITADO o su inicio ya paso ({@code LOAN_NOT_PENDING})
     * @throws co.prestalab.shared.exception.ConcurrentModificationException otra operacion cambio el prestamo
     */
    @Transactional
    public LoanResponse reject(Long loanId, String reason, AuthenticatedUser actor) {
        String note = reason == null ? "" : reason.strip();
        int length = note.codePointCount(0, note.length());
        if (length < Loan.REJECTION_NOTE_MIN_LENGTH || length > Loan.CLOSURE_NOTE_MAX_LENGTH) {
            throw new ValidationException("reason", LoanRejectionRequest.REASON_MESSAGE);
        }

        Loan loan = loans.findActiveByIdForUpdate(loanId).orElseThrow(LoanNotFoundException::new);
        // H-01: la hora se lee despues del bloqueo.
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        LoanStatus from = loan.getStatus();
        if (from != LoanStatus.SOLICITADO || now.toLocalDate().isAfter(loan.getStartDate())) {
            log.info("loan_reject_rejected loanId={} reason=LOAN_NOT_PENDING status={}", loanId, from);
            throw new InvalidLoanTransitionException(ErrorCode.LOAN_NOT_PENDING);
        }
        loan.rejectManually(actor.id(), note, now);
        transitions.commitTransition(loan, from, actor.id(), now);

        log.info("loan_rejected loanId={} actorId={} closureReason={}", loanId, actor.id(),
                ClosureReason.RECHAZO_MANUAL);
        return loanService.findById(loanId, actor);
    }

    // ---------------------------------------------------------------- reglas de la aprobacion

    /** Bloquea los equipos con {@code FOR UPDATE} en orden de id; uno ausente (baja) o en MANTENIMIENTO no se aprueba. */
    private Map<Long, EquipmentSnapshot> lockEquipment(Long loanId, List<LoanItem> items) {
        Set<Long> ids = new TreeSet<>();
        items.forEach(item -> ids.add(item.getEquipmentId()));
        Map<Long, EquipmentSnapshot> locked = new LinkedHashMap<>();
        catalog.lockForUpdate(ids).forEach(snapshot -> locked.put(snapshot.id(), snapshot));
        for (Long id : ids) {
            EquipmentSnapshot snapshot = locked.get(id);
            if (snapshot == null || !snapshot.requestable()) {
                log.info("loan_approve_rejected loanId={} reason=EQUIPMENT_UNAVAILABLE equipmentId={}", loanId, id);
                throw new EquipmentUnavailableException();
            }
        }
        return locked;
    }

    /**
     * Disponible = total vigente - retenidas en el rango efectivo que tendria la solicitud al aprobarse (RN-05a.3). La
     * lectura de lo retenido ocurre con los equipos ya bloqueados, asi que ve toda aprobacion anterior.
     */
    private void requireAvailability(Long loanId, List<LoanItem> items, Map<Long, EquipmentSnapshot> locked,
            RetentionRange range) {
        Map<Long, Integer> retained = usage.retainedUnits(locked.keySet(), range.start(), range.end());
        List<InsufficientUnitsException.Shortage> shortages = new ArrayList<>();
        for (LoanItem item : items) {
            EquipmentSnapshot equipment = locked.get(item.getEquipmentId());
            int available = Math.max(equipment.totalUnits() - retained.getOrDefault(item.getEquipmentId(), 0), 0);
            if (item.getQuantity() > available) {
                shortages.add(new InsufficientUnitsException.Shortage(equipment.id(), equipment.name(),
                        item.getQuantity(), available));
            }
        }
        if (!shortages.isEmpty()) {
            log.info("loan_approve_rejected loanId={} reason=INSUFFICIENT_UNITS equipments={}", loanId,
                    shortages.stream().map(InsufficientUnitsException.Shortage::equipmentId).toList());
            throw new InsufficientUnitsException(shortages);
        }
    }
}
