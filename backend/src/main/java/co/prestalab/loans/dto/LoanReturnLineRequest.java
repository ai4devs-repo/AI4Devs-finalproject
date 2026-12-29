package co.prestalab.loans.dto;

import co.prestalab.loans.domain.ReturnCondition;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Unidades de un equipo que vuelven en una condicion (RN-05c.2). Una linea cuya condicion no es BUENO exige
 * observacion no vacia (RN-05c.3, RN-05d.1); el error se asocia al campo {@code notes} de la linea.
 */
@LoanReturnLineRequest.ValidReturnLine
@Schema(description = "Unidades de un equipo que vuelven en una condición")
public record LoanReturnLineRequest(
        @Schema(description = "Condición en que vuelven las unidades. BUENO y CON_DESPERFECTOS vuelven a la "
                + "disponibilidad; DANADO y PERDIDO se restan del total del equipo (RN-05d.2). Cualquier otro valor "
                + "(p. ej. \"DAÑADO\" con tilde) responde 400 MALFORMED_REQUEST.", example = "CON_DESPERFECTOS",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        ReturnCondition condition,

        @Schema(description = "Unidades en esa condición; al menos 1.", example = "1", minimum = "1",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "{co.prestalab.validation.Required.message}")
        @Min(value = 1, message = "{co.prestalab.validation.MinQuantity.message}")
        Integer quantity,

        @Schema(description = "Observación, hasta 500 caracteres. Obligatoria y no vacía si la condición no es BUENO "
                + "(\"La observación es obligatoria\").", example = "Rayón en la carcasa", maxLength = 500,
                nullable = true)
        @Size(max = 500, message = "{co.prestalab.validation.MaxLength.message}")
        String notes) {

    /** La observacion es obligatoria y no vacia fuera de BUENO; un {@code condition} nulo se deja a {@code @NotNull}. */
    @Documented
    @Constraint(validatedBy = ReturnLineValidator.class)
    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    public @interface ValidReturnLine {

        String message() default "{co.prestalab.validation.NotesRequired.message}";

        Class<?>[] groups() default {};

        Class<? extends Payload>[] payload() default {};
    }

    /** Validador de {@link ValidReturnLine}. */
    public static class ReturnLineValidator implements ConstraintValidator<ValidReturnLine, LoanReturnLineRequest> {

        @Override
        public boolean isValid(LoanReturnLineRequest line, ConstraintValidatorContext context) {
            if (line == null || line.condition() == null || !line.condition().requiresNotes()
                    || (line.notes() != null && !line.notes().isBlank())) {
                return true;
            }
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
                    .addPropertyNode("notes").addConstraintViolation();
            return false;
        }
    }
}
