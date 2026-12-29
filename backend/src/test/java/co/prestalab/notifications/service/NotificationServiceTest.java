package co.prestalab.notifications.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.auth.api.UserDirectoryService;
import co.prestalab.loans.api.LoanNotificationView;
import co.prestalab.loans.api.LoanQueryService;
import co.prestalab.loans.api.event.LoanStatusChangedEvent;
import co.prestalab.notifications.domain.NotificationType;
import co.prestalab.notifications.dto.NotificationResponse;
import co.prestalab.notifications.entity.Notification;
import co.prestalab.notifications.exception.NotificationNotFoundException;
import co.prestalab.notifications.mapper.NotificationMapperImpl;
import co.prestalab.notifications.repository.NotificationRepository;
import co.prestalab.shared.dto.PageResponse;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.mapper.TimeMapper;
import co.prestalab.shared.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final LocalDateTime NOW = LocalDateTime.of(2031, 6, 10, 9, 0, 0);

    @Mock
    private NotificationRepository notifications;
    @Mock
    private UserDirectoryService users;
    @Mock
    private LoanQueryService loanQueries;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(BOGOTA).toInstant().plusMillis(789), BOGOTA);
        service = new NotificationService(notifications, users, loanQueries,
                new NotificationMapperImpl(new TimeMapper(BOGOTA)), clock);
    }

    private static LoanStatusChangedEvent closed(String reason) {
        return new LoanStatusChangedEvent(7L, 3L, "APROBADO", "RECHAZADO", reason, null, NOW, null);
    }

    private static Notification stored(long id, long recipient, long loan, LocalDateTime readAt) {
        try {
            Notification n = org.springframework.beans.BeanUtils.instantiateClass(
                    Notification.class.getDeclaredConstructor());
            ReflectionTestUtils.setField(n, "id", id);
            ReflectionTestUtils.setField(n, "recipientId", recipient);
            ReflectionTestUtils.setField(n, "loanId", loan);
            ReflectionTestUtils.setField(n, "type", NotificationType.NO_RECOGIDO);
            ReflectionTestUtils.setField(n, "readAt", readAt);
            ReflectionTestUtils.setField(n, "createdAt", NOW.minusHours(1));
            return n;
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void notPickedUpCreatesOneAlertForTheHolderAndOnePerActiveStaff() {
        when(users.findActiveIdsByRoles(List.of(Role.ENCARGADO))).thenReturn(List.of(10L, 11L));
        when(notifications.insertIfAbsent(anyLong(), eq(7L), eq("NO_RECOGIDO"), any())).thenReturn(1);

        int created = service.createForLoanEvent(closed("NO_RECOGIDO"));

        assertThat(created).isEqualTo(3);
        ArgumentCaptor<Long> recipients = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<LocalDateTime> createdAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(notifications, org.mockito.Mockito.times(3)).insertIfAbsent(recipients.capture(), eq(7L),
                eq("NO_RECOGIDO"), createdAt.capture());
        assertThat(recipients.getAllValues()).containsExactly(3L, 10L, 11L);
        assertThat(createdAt.getAllValues()).containsOnly(NOW);
    }

    @Test
    void theHolderWhoIsAlsoStaffReceivesASingleAlert() {
        when(users.findActiveIdsByRoles(List.of(Role.ENCARGADO))).thenReturn(List.of(3L));
        when(notifications.insertIfAbsent(anyLong(), anyLong(), any(), any())).thenReturn(1);

        assertThat(service.createForLoanEvent(closed("NO_RECOGIDO"))).isEqualTo(1);
    }

    @Test
    void repeatingTheEventCreatesNothingNew() {
        when(users.findActiveIdsByRoles(List.of(Role.ENCARGADO))).thenReturn(List.of(10L));
        when(notifications.insertIfAbsent(anyLong(), anyLong(), any(), any())).thenReturn(0);

        assertThat(service.createForLoanEvent(closed("NO_RECOGIDO"))).isZero();
    }

    @Test
    void unresolvedAlertsOnlyTheHolderWithoutLookingUpStaff() {
        when(notifications.insertIfAbsent(3L, 7L, "SIN_RESOLVER_A_TIEMPO", NOW)).thenReturn(1);

        assertThat(service.createForLoanEvent(closed("SIN_RESOLVER_A_TIEMPO"))).isEqualTo(1);

        verifyNoInteractions(users);
    }

    @Test
    void otherEventsCreateNothing() {
        assertThat(service.createForLoanEvent(closed("RECHAZO_MANUAL"))).isZero();
        assertThat(service.createForLoanEvent(closed(null))).isZero();

        verifyNoInteractions(notifications, users);
    }

    @Test
    void aFailingInsertPropagates() {
        when(notifications.insertIfAbsent(anyLong(), anyLong(), any(), any()))
                .thenThrow(new IllegalStateException("fk"));
        when(users.findActiveIdsByRoles(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.createForLoanEvent(closed("NO_RECOGIDO")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theInboxJoinsLoanDataInOneCallAndMapsTheTimes() {
        Notification n = stored(1, 3, 7, null);
        when(notifications.findByRecipientIdAndClosedAtIsNullAndDeletedAtIsNull(eq(3L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(n), PageRequest.of(0, 20), 1));
        when(loanQueries.findNotificationViews(anyCollection())).thenReturn(Map.of(7L, new LoanNotificationView(7L, 3L,
                "Ana Pérez", List.of(new LoanNotificationView.Item("Trípode", 2)), LocalDate.of(2031, 6, 10),
                LocalDate.of(2031, 6, 11), "No recogido")));

        PageResponse<NotificationResponse> page = service.findMine(3L, false, 0, 20);

        assertThat(page.content()).hasSize(1);
        NotificationResponse response = page.content().get(0);
        assertThat(response.type()).isEqualTo(NotificationType.NO_RECOGIDO);
        assertThat(response.requester()).isEqualTo("Ana Pérez");
        assertThat(response.items()).singleElement().satisfies(i -> assertThat(i.name()).isEqualTo("Trípode"));
        assertThat(response.reason()).isEqualTo("No recogido");
        assertThat(response.readAt()).isNull();
        assertThat(response.createdAt()).isEqualTo(NOW.minusHours(1).atZone(BOGOTA).toOffsetDateTime());
        verify(loanQueries).findNotificationViews(List.of(7L));
    }

    @Test
    void unreadOnlyUsesTheUnreadQueryAndCapsThePageSize() {
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        Page<Notification> empty = new PageImpl<>(List.of());
        when(notifications.findByRecipientIdAndClosedAtIsNullAndReadAtIsNullAndDeletedAtIsNull(eq(3L),
                pageable.capture())).thenReturn(empty);

        PageResponse<NotificationResponse> page = service.findMine(3L, true, -4, 500);

        assertThat(page.content()).isEmpty();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(50);
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getSort().toString()).isEqualTo("createdAt: DESC,id: DESC");
        verifyNoInteractions(loanQueries);
    }

    @Test
    void countsOnlyUnreadAndOpenAlertsOfThePerson() {
        when(notifications.countByRecipientIdAndClosedAtIsNullAndReadAtIsNullAndDeletedAtIsNull(3L)).thenReturn(4L);

        assertThat(service.countUnread(3L).count()).isEqualTo(4L);
    }

    @Test
    void markingReadStoresTheClockInstant() {
        Notification n = stored(1, 3, 7, null);
        when(notifications.findByIdAndRecipientIdAndDeletedAtIsNull(1L, 3L)).thenReturn(Optional.of(n));

        service.markRead(1L, 3L);

        assertThat(n.getReadAt()).isEqualTo(NOW);
        verify(notifications).save(n);
    }

    @Test
    void markingReadTwiceKeepsTheFirstReadAt() {
        LocalDateTime first = NOW.minusDays(1);
        Notification n = stored(1, 3, 7, first);
        when(notifications.findByIdAndRecipientIdAndDeletedAtIsNull(1L, 3L)).thenReturn(Optional.of(n));

        service.markRead(1L, 3L);

        assertThat(n.getReadAt()).isEqualTo(first);
        verify(notifications, never()).save(any());
    }

    @Test
    void readingSomeoneElsesOrMissingAlertIsNotFound() {
        when(notifications.findByIdAndRecipientIdAndDeletedAtIsNull(1L, 9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.markRead(1L, 9L)).isInstanceOf(NotificationNotFoundException.class)
                .hasMessageContaining(ErrorCode.NOTIFICATION_NOT_FOUND.template());
    }
}
