package co.prestalab.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.auth.api.StudentLockSnapshot;
import co.prestalab.auth.api.UserSummaryView;
import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class UserDirectoryServiceImplTest {

    @Mock
    private UserRepository users;

    private UserDirectoryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new UserDirectoryServiceImpl(users);
    }

    private static User student(long id, String name) {
        User user = User.registerStudent(name, name.toLowerCase().replace(' ', '.') + "@institucion.edu", "hash");
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    @Test
    void lockingAnActiveStudentReturnsItsNameAndActive() {
        when(users.findActiveByIdForUpdate(15L)).thenReturn(Optional.of(student(15, "Ana Pérez")));

        assertThat(service.lockStudentForUpdate(15L)).isEqualTo(new StudentLockSnapshot(15L, "Ana Pérez", true));
    }

    @Test
    void lockingAnAccountDeactivatedWhileWaitingReturnsAnInactiveSnapshot() {
        when(users.findActiveByIdForUpdate(15L)).thenReturn(Optional.empty());

        assertThat(service.lockStudentForUpdate(15L)).isEqualTo(new StudentLockSnapshot(15L, null, false));
    }

    @Test
    void summariesAreReadInOneQueryForTheDistinctIds() {
        when(users.findAllById(Set.of(15L, 3L))).thenReturn(List.of(student(15, "Ana Pérez"), student(3, "Luis Gómez")));

        Map<Long, UserSummaryView> summaries = service.findSummaries(List.of(15L, 3L, 15L));

        assertThat(summaries).containsOnlyKeys(15L, 3L);
        assertThat(summaries.get(3L)).isEqualTo(new UserSummaryView(3L, "Luis Gómez", "luis.gómez@institucion.edu"));
        verify(users).findAllById(Set.of(15L, 3L));
    }

    @Test
    void summariesOfNothingDoNotHitTheDatabase() {
        assertThat(service.findSummaries(List.of())).isEmpty();
        assertThat(service.findSummaries(java.util.Arrays.asList((Long) null))).isEmpty();

        verifyNoInteractions(users);
    }

    @Test
    void activeIdsByRolesAskForTheDistinctRoles() {
        when(users.findActiveIdsByRoleIn(Set.of(co.prestalab.shared.security.Role.ENCARGADO))).thenReturn(List.of(4L, 9L));

        assertThat(service.findActiveIdsByRoles(List.of(co.prestalab.shared.security.Role.ENCARGADO,
                co.prestalab.shared.security.Role.ENCARGADO))).containsExactly(4L, 9L);
    }

    @Test
    void activeIdsOfNoRolesDoNotHitTheDatabase() {
        assertThat(service.findActiveIdsByRoles(List.of())).isEmpty();
        assertThat(service.findActiveIdsByRoles(null)).isEmpty();

        verifyNoInteractions(users);
    }

    @Test
    void activeIdsByEmailsNormalizeTheEmailsAndIndexTheResultByEmail() {
        when(users.findAllByEmailInAndDeletedAtIsNull(Set.of("ana.perez@institucion.edu", "luis.gomez@institucion.edu")))
                .thenReturn(List.of(student(15, "Ana Perez"), student(3, "Luis Gomez")));

        Map<String, Long> ids = service.findActiveIdsByEmails(
                List.of(" Ana.Perez@Institucion.edu ", "luis.gomez@institucion.edu", "", "  "));

        assertThat(ids).containsEntry("ana.perez@institucion.edu", 15L).containsEntry("luis.gomez@institucion.edu", 3L)
                .hasSize(2);
    }

    @Test
    void activeIdsByEmailsLeaveOutTheEmailsWithoutAnActiveAccount() {
        when(users.findAllByEmailInAndDeletedAtIsNull(Set.of("ana.perez@institucion.edu", "baja@institucion.edu")))
                .thenReturn(List.of(student(15, "Ana Perez")));

        assertThat(service.findActiveIdsByEmails(List.of("ana.perez@institucion.edu", "baja@institucion.edu")))
                .containsOnlyKeys("ana.perez@institucion.edu");
    }

    @Test
    void activeIdsOfNoEmailsDoNotHitTheDatabase() {
        assertThat(service.findActiveIdsByEmails(List.of())).isEmpty();
        assertThat(service.findActiveIdsByEmails(null)).isEmpty();
        assertThat(service.findActiveIdsByEmails(java.util.Arrays.asList((String) null))).isEmpty();

        verifyNoInteractions(users);
    }
}
