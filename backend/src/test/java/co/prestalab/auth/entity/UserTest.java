package co.prestalab.auth.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.shared.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class UserTest {

    private static final String HASH = "$2a$10$abcdefghijklmnopqrstuuJ7d0O7q7JcQ0vF1m8m8m8m8m8m8m8m8";

    @Test
    void registerStudentAlwaysCreatesAnEstudianteWithNormalizedData() {
        User user = User.registerStudent("  Ana Pérez ", "  Ana.Perez@Institucion.EDU ", HASH);

        assertThat(user.getRole()).isEqualTo(Role.ESTUDIANTE);
        assertThat(user.getEmail()).isEqualTo("ana.perez@institucion.edu");
        assertThat(user.getFullName()).isEqualTo("Ana Pérez");
        assertThat(user.getPasswordHash()).isEqualTo(HASH);
        assertThat(user.isActive()).isTrue();
    }

    @Test
    void provisionKeepsTheGivenRole() {
        assertThat(User.provision("Admin", "admin@institucion.edu", HASH, Role.ADMIN).getRole())
                .isEqualTo(Role.ADMIN);
    }

    @Test
    void rejectsMissingRequiredData() {
        assertThatThrownBy(() -> User.registerStudent(" ", "ana@institucion.edu", HASH))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("fullName");
        assertThatThrownBy(() -> User.registerStudent("Ana", null, HASH))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("email");
        assertThatThrownBy(() -> User.registerStudent("Ana", "ana@institucion.edu", ""))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("passwordHash");
        assertThatThrownBy(() -> User.provision("Ana", "ana@institucion.edu", HASH, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void softDeleteUsesTheApplicationClockAndDeactivatesTheAccount() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-10T14:05:00Z"), ZoneId.of("America/Bogota"));
        User user = User.registerStudent("Ana", "ana@institucion.edu", HASH);

        user.softDelete(clock);

        assertThat(user.isActive()).isFalse();
        assertThat(user.getDeletedAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 9, 5));
    }
}
