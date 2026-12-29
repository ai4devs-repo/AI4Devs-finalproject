package co.prestalab.loans.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Resultado de {@code POST /api/loans/{id}/return}: el prestamo ya DEVUELTO y los APROBADO afectados. */
@Schema(description = "Préstamo devuelto y préstamos aprobados afectados por la devolución")
public record LoanReturnResponse(
        @Schema(description = "El préstamo en estado DEVUELTO, con `returnedAt`, `items[].returns` e historial.")
        LoanResponse loan,
        @Schema(description = "Préstamos APROBADO que quedan con más unidades que el total del equipo tras restar "
                + "unidades DANADO o PERDIDO (cada préstamo se compara solo contra el nuevo total del equipo). Solo "
                + "informa: no se rechazan (RN-05d.4). Vacío si no hay devolución con unidades DANADO o PERDIDO.")
        List<LoanSummaryResponse> affectedApprovedLoans) {}
