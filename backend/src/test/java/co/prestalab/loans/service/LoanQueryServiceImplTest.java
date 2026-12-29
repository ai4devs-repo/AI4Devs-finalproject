package co.prestalab.loans.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.auth.api.UserDirectoryService;
import co.prestalab.auth.api.UserSummaryView;
import co.prestalab.catalog.api.EquipmentCatalogService;
import co.prestalab.catalog.api.EquipmentSummaryView;
import co.prestalab.loans.api.LoanNotificationView;
import co.prestalab.loans.domain.ClosureReason;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.repository.LoanItemRepository;
import co.prestalab.loans.repository.LoanRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class LoanQueryServiceImplTest {

    @Mock
    private LoanRepository loans;
    @Mock
    private LoanItemRepository loanItems;
    @Mock
    private EquipmentCatalogService catalog;
    @Mock
    private UserDirectoryService users;
    @InjectMocks
    private LoanQueryServiceImpl service;

    private static Loan loan(long id, long student) {
        Loan loan = Loan.request(student, LocalDate.of(2031, 6, 10), LocalDate.of(2031, 6, 11));
        ReflectionTestUtils.setField(loan, "id", id);
        return loan;
    }

    private static LoanItem item(Loan loan, long equipmentId, int quantity) {
        LoanItem item = LoanItem.of(loan, equipmentId, quantity);
        ReflectionTestUtils.setField(item, "loanId", loan.getId());
        return item;
    }

    @Test
    void buildsTheViewsWithFourReadsAndTheEffectiveEndDateAndVisibleReason() {
        Loan notPicked = loan(7, 3);
        ReflectionTestUtils.setField(notPicked, "closureReason", ClosureReason.NO_RECOGIDO);
        Loan delivered = loan(8, 4);
        ReflectionTestUtils.setField(delivered, "effectiveEndDate", LocalDate.of(2031, 6, 12));
        when(loans.findAllById(Set.of(7L, 8L, 99L))).thenReturn(List.of(notPicked, delivered));
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(7L, 8L)))
                .thenReturn(List.of(item(notPicked, 1, 2), item(delivered, 2, 1)));
        when(catalog.findSummaries(Set.of(1L, 2L))).thenReturn(Map.of(1L, new EquipmentSummaryView(1L, "LN-1", "Trípode"),
                2L, new EquipmentSummaryView(2L, "LN-2", "Proyector")));
        when(users.findSummaries(Set.of(3L, 4L))).thenReturn(Map.of(3L, new UserSummaryView(3L, "Ana Pérez", "a@x"),
                4L, new UserSummaryView(4L, "Luis Gómez", "l@x")));

        Map<Long, LoanNotificationView> views = service.findNotificationViews(List.of(7L, 8L, 99L, 7L));

        assertThat(views).containsOnlyKeys(7L, 8L);
        assertThat(views.get(7L)).isEqualTo(new LoanNotificationView(7L, 3L, "Ana Pérez",
                List.of(new LoanNotificationView.Item("Trípode", 2)), LocalDate.of(2031, 6, 10),
                LocalDate.of(2031, 6, 11), "No recogido"));
        assertThat(views.get(8L).endDate()).isEqualTo(LocalDate.of(2031, 6, 12));
        assertThat(views.get(8L).reason()).isNull();
        verify(catalog).findSummaries(Set.of(1L, 2L));
    }

    @Test
    void noIdsOrNoLoansFoundDoNotQueryTheRest() {
        assertThat(service.findNotificationViews(List.of())).isEmpty();
        when(loans.findAllById(anyCollection())).thenReturn(List.of());

        assertThat(service.findNotificationViews(List.of(5L))).isEmpty();

        verifyNoInteractions(loanItems, catalog, users);
    }

    @Test
    void missingEquipmentOrOwnerShowAPlaceholderInsteadOfFailing() {
        Loan l = loan(7, 3);
        when(loans.findAllById(Set.of(7L))).thenReturn(List.of(l));
        when(loanItems.findByLoanIdInAndDeletedAtIsNullOrderByLoanIdAscIdAsc(List.of(7L)))
                .thenReturn(List.of(item(l, 1, 2)));
        when(catalog.findSummaries(Set.of(1L))).thenReturn(Map.of());
        when(users.findSummaries(Set.of(3L))).thenReturn(Map.of());

        LoanNotificationView view = service.findNotificationViews(List.of(7L)).get(7L);

        assertThat(view.requester()).isEqualTo("—");
        assertThat(view.items()).singleElement().satisfies(i -> assertThat(i.name()).isEqualTo("—"));
    }
}
