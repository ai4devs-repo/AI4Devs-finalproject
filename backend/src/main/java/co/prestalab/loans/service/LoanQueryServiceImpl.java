package co.prestalab.loans.service;

import co.prestalab.auth.api.UserDirectoryService;
import co.prestalab.auth.api.UserSummaryView;
import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.catalog.api.EquipmentSummaryView;
import co.prestalab.loans.api.LoanNotificationView;
import co.prestalab.loans.api.LoanQueryService;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Implementacion de {@link LoanQueryService}: cuatro consultas por llamada, sin importar cuantos prestamos se pidan. */
@Service
@RequiredArgsConstructor
public class LoanQueryServiceImpl implements LoanQueryService {

    private static final String UNKNOWN = "—";

    private final LoanRepository loans;
    private final LoanItemRepository loanItems;
    private final EquipmentCatalogService catalog;
    private final UserDirectoryService users;

    @Override
    @Transactional(readOnly = true)
    public Map<Long, LoanNotificationView> findNotificationViews(Collection<Long> loanIds) {
        Set<Long> ids = new LinkedHashSet<>(loanIds);
        ids.remove(null);
        Map<Long, LoanNotificationView> views = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return views;
        }
        List<Loan> found = loans.findAllById(ids).stream().filter(loan -> !loan.isDeleted()).toList();
        if (found.isEmpty()) {
            return views;
        }
        Map<Long, List<LoanItem>> itemsByLoan = loanItems
                .findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(found.stream().map(Loan::getId).toList())
                .stream().collect(Collectors.groupingBy(LoanItem::getLoanId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, EquipmentSummaryView> equipment = catalog.findSummaries(itemsByLoan.values().stream()
                .flatMap(Collection::stream).map(LoanItem::getEquipmentId).collect(Collectors.toSet()));
        Map<Long, UserSummaryView> owners =
                users.findSummaries(found.stream().map(Loan::getStudentId).collect(Collectors.toSet()));
        for (Loan loan : found) {
            List<LoanNotificationView.Item> items = new ArrayList<>();
            for (LoanItem item : itemsByLoan.getOrDefault(loan.getId(), List.of())) {
                EquipmentSummaryView summary = equipment.get(item.getEquipmentId());
                items.add(new LoanNotificationView.Item(summary == null ? UNKNOWN : summary.name(),
                        item.getQuantity()));
            }
            UserSummaryView owner = owners.get(loan.getStudentId());
            String reason = loan.getClosureReason() == null ? null
                    : loan.getClosureReason().visibleNote(loan.getClosureNote());
            views.put(loan.getId(), new LoanNotificationView(loan.getId(), loan.getStudentId(),
                    owner == null ? UNKNOWN : owner.fullName(), List.copyOf(items), loan.getStartDate(),
                    loan.getEffectiveEndDate() != null ? loan.getEffectiveEndDate() : loan.getEndDate(), reason));
        }
        return views;
    }
}
