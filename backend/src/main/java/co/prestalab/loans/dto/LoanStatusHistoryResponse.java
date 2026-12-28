package co.prestalab.loans.dto;

import co.prestalab.loans.domain.LoanStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

/** Una transicion del prestamo, en orden cronologico. */
@Schema(description = "Transición de estado de un préstamo")
public record LoanStatusHistoryResponse(
        @Schema(description = "Estado anterior; null en la creación.", nullable = true) LoanStatus fromStatus,
        LoanStatus toStatus,
        @Schema(description = "Instante del cambio, con el desplazamiento de America/Bogota.", example = "2026-11-03T14:22:05-05:00")
        OffsetDateTime changedAt,
        @Schema(description = "Nombre de quien hizo el cambio; null cuando lo hizo el sistema.", nullable = true,
                example = "Ana Pérez") String changedBy) {}
