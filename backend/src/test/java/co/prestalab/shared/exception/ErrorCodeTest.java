package co.prestalab.shared.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class ErrorCodeTest {

    @Test
    void everyCodeHasTextAndSlug() {
        Arrays.stream(ErrorCode.values()).forEach(code -> {
            assertThat(code.template()).isNotBlank();
            assertThat(code.slug()).matches("[a-z]+(-[a-z]+)*");
        });
    }

    @Test
    void slugIsKebabCase() {
        assertThat(ErrorCode.INSUFFICIENT_UNITS.slug()).isEqualTo("insufficient-units");
    }

    @Test
    void messagesMatchTheStories() {
        assertThat(ErrorCode.INVALID_CREDENTIALS.message()).isEqualTo("Credenciales inválidas");
        assertThat(ErrorCode.ACCESS_DENIED.message()).isEqualTo("Acceso denegado");
        assertThat(ErrorCode.LOAN_NOT_PENDING.message()).isEqualTo("Solo se resuelven solicitudes pendientes");
        assertThat(ErrorCode.OUTSIDE_APPROVAL_HOURS.message()).isEqualTo("Las aprobaciones se hacen de 8:00 AM a 5:00 PM");
    }

    @Test
    void argumentsAreAppliedWithoutThousandsSeparator() {
        assertThat(ErrorCode.COMMITTED_UNITS.message(1500)).isEqualTo("Hay 1500 unidades comprometidas");
        assertThat(ErrorCode.INTERNAL_ERROR.message("abc-123"))
                .isEqualTo("Ocurrió un error inesperado. Código de referencia: abc-123");
    }
}
