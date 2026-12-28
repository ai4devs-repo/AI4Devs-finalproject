package co.prestalab.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.auth.service.AccountProvisioningService.BootstrapResult;
import co.prestalab.shared.security.Role;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AccountProvisioningServiceTest {

    private static final String BCRYPT = "$2a$10$" + "a".repeat(53);

    @Mock
    private UserRepository users;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private DataSource dataSource;
    @Mock
    private Connection connection;
    @Mock
    private PreparedStatement statement;
    @Mock
    private ResultSet resultSet;

    private AccountProvisioningService service;

    @BeforeEach
    void setUp() {
        service = new AccountProvisioningService(users, passwordEncoder, dataSource);
    }

    private void stubLock(int acquired) throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getInt(1)).thenReturn(acquired);
    }

    @Test
    void createsAMissingAccountWithTheEncodedPassword() {
        when(users.existsByEmail("a@institucion.edu")).thenReturn(false);
        when(passwordEncoder.encode("Demo2024")).thenReturn(BCRYPT);

        assertThat(service.provisionIfMissing("Ana", " A@Institucion.edu ", "Demo2024", Role.ENCARGADO)).isTrue();

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("a@institucion.edu");
        assertThat(saved.getValue().getRole()).isEqualTo(Role.ENCARGADO);
        assertThat(saved.getValue().getPasswordHash()).isEqualTo(BCRYPT);
    }

    @Test
    void doesNotTouchAnExistingAccountAndSkipsBcrypt() {
        when(users.existsByEmail("a@institucion.edu")).thenReturn(true);

        assertThat(service.provisionIfMissing("Ana", "a@institucion.edu", "Demo2024", Role.ADMIN)).isFalse();

        verify(users, never()).saveAndFlush(any());
        verify(passwordEncoder, never()).encode(anyString());
    }

    @Test
    void losingTheUniqueRaceIsNotAnError() {
        when(users.existsByEmail(anyString())).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn(BCRYPT);
        when(users.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_users_email"));

        assertThat(service.provisionIfMissing("Ana", "a@institucion.edu", "Demo2024", Role.ESTUDIANTE)).isFalse();
    }

    @Test
    void seedPasswordMustMeetRn01a3() {
        assertThat(service.isAcceptableSeedPassword("Demo2024")).isTrue();
        assertThat(service.isAcceptableSeedPassword("corta1")).isFalse();
        assertThat(service.isAcceptableSeedPassword("sinnumeros")).isFalse();
        assertThat(service.isAcceptableSeedPassword("   ")).isFalse();
        assertThat(service.isAcceptableSeedPassword(null)).isFalse();
    }

    @Test
    void bootstrapNeedsAllThreeVariablesAndABcryptHash() {
        assertThat(service.bootstrapAdminIfNone("", "Admin", BCRYPT)).isEqualTo(BootstrapResult.MISSING_CONFIGURATION);
        assertThat(service.bootstrapAdminIfNone("a@institucion.edu", null, BCRYPT))
                .isEqualTo(BootstrapResult.MISSING_CONFIGURATION);
        assertThat(service.bootstrapAdminIfNone("a@institucion.edu", "Admin", "claro123"))
                .isEqualTo(BootstrapResult.INVALID_HASH);
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void bootstrapCreatesTheAdminOnlyWhenThereIsNone() throws Exception {
        stubLock(1);
        when(users.existsByRoleAndDeletedAtIsNull(Role.ADMIN)).thenReturn(false);
        when(users.existsByEmail("root@institucion.edu")).thenReturn(false);

        assertThat(service.bootstrapAdminIfNone("Root@Institucion.edu", "Root", BCRYPT))
                .isEqualTo(BootstrapResult.CREATED);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo(Role.ADMIN);
        assertThat(saved.getValue().getPasswordHash()).isEqualTo(BCRYPT);
        verify(connection).close();
    }

    @Test
    void bootstrapDoesNothingWhenAnActiveAdminExistsAndReleasesTheLock() throws Exception {
        stubLock(1);
        when(users.existsByRoleAndDeletedAtIsNull(Role.ADMIN)).thenReturn(true);

        assertThat(service.bootstrapAdminIfNone("root@institucion.edu", "Root", BCRYPT))
                .isEqualTo(BootstrapResult.ALREADY_PRESENT);

        verify(users, never()).saveAndFlush(any());
        verify(statement, org.mockito.Mockito.atLeast(2)).setString(org.mockito.ArgumentMatchers.eq(1),
                org.mockito.ArgumentMatchers.eq(AccountProvisioningService.BOOTSTRAP_LOCK));
    }

    @Test
    void bootstrapNeverTakesOverAnExistingEmail() throws Exception {
        stubLock(1);
        when(users.existsByRoleAndDeletedAtIsNull(Role.ADMIN)).thenReturn(false);
        when(users.existsByEmail("root@institucion.edu")).thenReturn(true);

        assertThat(service.bootstrapAdminIfNone("root@institucion.edu", "Root", BCRYPT))
                .isEqualTo(BootstrapResult.EMAIL_TAKEN);
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void bootstrapRaceLostOnTheUniqueEmailIsNotAnError() throws Exception {
        stubLock(1);
        when(users.existsByRoleAndDeletedAtIsNull(Role.ADMIN)).thenReturn(false);
        when(users.existsByEmail(anyString())).thenReturn(false);
        when(users.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_users_email"));

        assertThat(service.bootstrapAdminIfNone("root@institucion.edu", "Root", BCRYPT))
                .isEqualTo(BootstrapResult.ALREADY_PRESENT);
    }

    @Test
    void bootstrapStillRunsIfTheNamedLockTimesOutButDoesNotReleaseIt() throws Exception {
        stubLock(0);
        when(users.existsByRoleAndDeletedAtIsNull(Role.ADMIN)).thenReturn(true);

        assertThat(service.bootstrapAdminIfNone("root@institucion.edu", "Root", BCRYPT))
                .isEqualTo(BootstrapResult.ALREADY_PRESENT);

        // Solo GET_LOCK: sin RELEASE_LOCK porque nunca se obtuvo.
        verify(connection, org.mockito.Mockito.times(1)).prepareStatement(anyString());
        verify(statement, never()).setInt(org.mockito.ArgumentMatchers.eq(1), anyInt());
    }
}
