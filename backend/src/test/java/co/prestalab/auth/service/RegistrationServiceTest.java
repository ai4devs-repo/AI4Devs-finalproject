package co.prestalab.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.prestalab.auth.dto.RegisterRequest;
import co.prestalab.auth.dto.UserResponse;
import co.prestalab.auth.entity.User;
import co.prestalab.auth.exception.EmailAlreadyRegisteredException;
import co.prestalab.auth.mapper.UserMapper;
import co.prestalab.auth.mapper.UserMapperImpl;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.auth.security.RegistrationRateLimiter;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.TooManyRequestsException;
import co.prestalab.shared.security.Role;
import java.sql.SQLException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class RegistrationServiceTest {

    private static final String IP = "203.0.113.7";

    @Mock
    private UserRepository users;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private RegistrationRateLimiter rateLimiter;

    private final UserMapper mapper = new UserMapperImpl();
    private RegistrationService service;

    @BeforeEach
    void setUp() {
        service = new RegistrationService(users, passwordEncoder, mapper, rateLimiter);
    }

    private static RegisterRequest request() {
        return new RegisterRequest("  Ana Pérez ", "  Ana@Institucion.EDU ", "Clave2024");
    }

    @Test
    void registersAStudentWithNormalizedEmailAndHashedPassword() {
        when(users.existsByEmail("ana@institucion.edu")).thenReturn(false);
        when(passwordEncoder.encode("Clave2024")).thenReturn("$2a$10$hash");
        when(users.saveAndFlush(any(User.class))).thenAnswer(call -> {
            User saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 15L);
            return saved;
        });

        UserResponse response = service.register(request(), IP);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("ana@institucion.edu");
        assertThat(saved.getValue().getFullName()).isEqualTo("Ana Pérez");
        assertThat(saved.getValue().getPasswordHash()).isEqualTo("$2a$10$hash").isNotEqualTo("Clave2024");
        assertThat(saved.getValue().getRole()).isEqualTo(Role.ESTUDIANTE);
        assertThat(response).isEqualTo(new UserResponse(15L, "Ana Pérez", "ana@institucion.edu", Role.ESTUDIANTE));
    }

    @Test
    void appliesTheRateLimitBeforeTouchingTheDatabase() {
        InOrder order = Mockito.inOrder(rateLimiter, users);
        when(users.existsByEmail(anyString())).thenReturn(true);

        assertThatThrownBy(() -> service.register(request(), IP)).isInstanceOf(EmailAlreadyRegisteredException.class);

        order.verify(rateLimiter).checkAndRecord(IP);
        order.verify(users).existsByEmail("ana@institucion.edu");
    }

    @Test
    void rejectsWhenTheRateLimitIsExceededWithoutQueryingOrHashing() {
        doThrow(new TooManyRequestsException(600)).when(rateLimiter).checkAndRecord(IP);

        assertThatThrownBy(() -> service.register(request(), IP))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        ex -> assertThat(ex.getRetryAfterSeconds()).isEqualTo(600));

        verifyNoInteractions(users, passwordEncoder);
    }

    @Test
    void rejectsAnExistingEmail() {
        when(users.existsByEmail("ana@institucion.edu")).thenReturn(true);

        assertThatThrownBy(() -> service.register(request(), IP))
                .isInstanceOfSatisfying(EmailAlreadyRegisteredException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(ErrorCode.EMAIL_ALREADY_REGISTERED);
                    assertThat(ex.getMessage()).isEqualTo("Ya existe una cuenta asociada a ese correo");
                });

        verify(users, never()).saveAndFlush(any());
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void translatesTheUniqueViolationOfARaceIntoEmailAlreadyRegistered() {
        when(users.existsByEmail(anyString())).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$hash");
        when(users.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("could not execute",
                new ConstraintViolationException("Duplicate entry", new SQLException("dup"), "users.uk_users_email")));

        assertThatThrownBy(() -> service.register(request(), IP)).isInstanceOf(EmailAlreadyRegisteredException.class);
    }

    @Test
    void translatesTheUniqueViolationEvenWhenOnlyTheMessageNamesTheConstraint() {
        when(users.existsByEmail(anyString())).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$hash");
        when(users.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException(
                "Duplicate entry 'x' for key 'users.uk_users_email'"));

        assertThatThrownBy(() -> service.register(request(), IP)).isInstanceOf(EmailAlreadyRegisteredException.class);
    }

    @Test
    void doesNotHideOtherIntegrityViolations() {
        DataIntegrityViolationException other = new DataIntegrityViolationException("Data too long for column 'x'",
                new ConstraintViolationException("Data too long", new SQLException("long"), "users.chk_other"));
        when(users.existsByEmail(anyString())).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$hash");
        when(users.saveAndFlush(any(User.class))).thenThrow(other);

        assertThatThrownBy(() -> service.register(request(), IP)).isSameAs(other);
    }
}
