package co.prestalab.shared.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class BusinessExceptionTest {

    @Test
    void carriesCodeMessageAndNoStackTrace() {
        var ex = new ConflictException(ErrorCode.COMMITTED_UNITS, 3);

        assertThat(ex.getCode()).isEqualTo(ErrorCode.COMMITTED_UNITS);
        assertThat(ex.getMessage()).isEqualTo("Hay 3 unidades comprometidas");
        assertThat(ex.getStackTrace()).isEmpty();
        assertThat(ex.getCause()).isNull();
    }

    @Test
    void propertiesAreExposedButImmutable() {
        var ex = new ConflictException(ErrorCode.INSUFFICIENT_UNITS).with("items", List.of("x"));

        assertThat(ex.getProperties()).containsEntry("items", List.of("x"));
        assertThatThrownBy(() -> ex.getProperties().put("otro", 1)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void validationExceptionBuildsFieldErrors() {
        var ex = new ValidationException("categoryId", "Categoría inexistente");

        assertThat(ex.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThat(ex.getProperties().get("errors"))
                .isEqualTo(List.of(new FieldErrorDetail("categoryId", "Categoría inexistente")));
    }

    @Test
    void tooManyRequestsKeepsRetryAfter() {
        assertThat(new TooManyRequestsException(900).getRetryAfterSeconds()).isEqualTo(900);
        assertThat(new ConcurrentModificationException().getCode()).isEqualTo(ErrorCode.CONCURRENT_MODIFICATION);
    }
}
