package co.prestalab.loans.service;

import co.prestalab.catalog.api.EquipmentUsageService;
import co.prestalab.loans.domain.LoanStatus;
import co.prestalab.loans.domain.RetentionRange;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.exception.LoanNotFoundException;
import co.prestalab.loans.repository.LoanRepository;
import co.prestalab.loans.repository.LoanRetentionRepository;
import co.prestalab.loans.repository.LoanRetirementRepository;
import co.prestalab.shared.exception.ConcurrentModificationException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Unidades retenidas y comprometidas de los equipos (PLAB-57; HU-03 y HU-02a; A-5 del plan tecnico). Implementa el
 * contrato {@link EquipmentUsageService} que define {@code catalog}. Las dos cuentas usan el mismo rango efectivo de
 * retencion ({@link RetentionRange}): la retenida lo aplica en SQL para toda la pagina y la comprometida lo evalua en
 * Java sobre los prestamos que retienen. El "ahora" sale siempre del {@link Clock}, nunca de MySQL.
 */
@Service
@RequiredArgsConstructor
public class EquipmentUsageServiceImpl implements EquipmentUsageService {

    private static final Logger log = LoggerFactory.getLogger(EquipmentUsageServiceImpl.class);

    private final LoanRetentionRepository retention;
    private final Clock clock;
    private final LoanRetirementRepository retirement;
    private final LoanRepository loans;
    private final LoanTransitionService transitions;

    @Override
    @Transactional(readOnly = true)
    public int retainedUnits(Long equipmentId, LocalDate from, LocalDate to) {
        return retainedUnits(List.of(equipmentId), from, to).getOrDefault(equipmentId, 0);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Integer> retainedUnits(Collection<Long> equipmentIds, LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("El rango de fechas es obligatorio");
        }
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("to no puede ser anterior a from");
        }
        Map<Long, Integer> retained = zeroes(equipmentIds);
        if (retained.isEmpty()) {
            return retained;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        retention.retainedUnits(retained.keySet(), from, to, now, now.toLocalDate())
                .forEach(row -> retained.put(row.getEquipmentId(), Math.toIntExact(row.getRetained())));
        log.debug("retained_units_computed equipments={} from={} to={}", retained.size(), from, to);
        return retained;
    }

    @Override
    @Transactional(readOnly = true)
    public int committedUnits(Long equipmentId) {
        return committedUnits(List.of(equipmentId)).getOrDefault(equipmentId, 0);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Integer> committedUnits(Collection<Long> equipmentIds) {
        Map<Long, Integer> committed = zeroes(equipmentIds);
        if (committed.isEmpty()) {
            return committed;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        Map<Long, List<RetentionRange.Held>> byEquipment = new LinkedHashMap<>();
        for (LoanRetentionRepository.HeldRow row : retention.heldFromToday(committed.keySet(), now, today)) {
            RetentionRange.of(LoanStatus.valueOf(row.getStatus()), row.getStartDate(), row.getEndDate(),
                            row.getPickupDeadline(), now)
                    .ifPresent(range -> byEquipment.computeIfAbsent(row.getEquipmentId(), id -> new ArrayList<>())
                            .add(new RetentionRange.Held(range, row.getQuantity())));
        }
        byEquipment.forEach((id, held) -> committed.put(id, RetentionRange.peakUnits(held, today)));
        return committed;
    }

    /** Una entrada con 0 por cada id distinto, en el orden recibido; ignora ids nulos. */
    private static Map<Long, Integer> zeroes(Collection<Long> equipmentIds) {
        Set<Long> distinct = new LinkedHashSet<>(equipmentIds);
        distinct.remove(null);
        Map<Long, Integer> zeroes = new LinkedHashMap<>();
        distinct.forEach(id -> zeroes.put(id, 0));
        return zeroes;
    }

    @Override
    @Transactional
    public List<Long> lockLoansForRetirement(Long equipmentId) {
        return retirement.lockRequestedLoanIds(equipmentId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasActiveLoans(Long equipmentId) {
        return retirement.existsActive(equipmentId, LocalDateTime.now(clock)) > 0;
    }

    @Override
    @Transactional
    public List<Long> rejectPendingRequests(Long equipmentId, Long actorId, Collection<Long> lockedLoanIds) {
        Set<Long> locked = new LinkedHashSet<>(lockedLoanIds);
        if (!locked.containsAll(retirement.requestedLoanIds(equipmentId))) {
            log.warn("equipment_retirement_conflict equipmentId={} reason=NEW_REQUEST", equipmentId);
            throw new ConcurrentModificationException();
        }
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        List<Long> rejected = new ArrayList<>();
        for (Long loanId : locked) {
            Loan loan = loans.findActiveByIdForUpdate(loanId).orElseThrow(LoanNotFoundException::new);
            if (loan.getStatus() != LoanStatus.SOLICITADO) {
                throw new ConcurrentModificationException();
            }
            if (loan.getStartDate().isBefore(now.toLocalDate())) {
                loan.closeUnresolved(now);
                transitions.commitTransition(loan, LoanStatus.SOLICITADO, null, now);
            } else {
                loan.rejectForRetiredEquipment(actorId, now);
                transitions.commitTransition(loan, LoanStatus.SOLICITADO, actorId, now);
                rejected.add(loanId);
            }
        }
        log.info("equipment_retirement_requests_closed equipmentId={} rejected={} total={}", equipmentId,
                rejected.size(), locked.size());
        return rejected;
    }
}
