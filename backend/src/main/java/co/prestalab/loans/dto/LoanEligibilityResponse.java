package co.prestalab.loans.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Si el estudiante puede solicitar hoy (GET /api/loans/mine/eligibility). {@code blockedUntil} llega con SH-03
 * (sanciones, cambio aditivo): hoy solo existen el limite de 3 y el bloqueo por un VENCIDO sin devolver.
 */
@Schema(description = "Elegibilidad del estudiante para solicitar un préstamo")
public record LoanEligibilityResponse(
        @Schema(description = "Préstamos en curso: SOLICITADO (con inicio hoy o posterior), APROBADO (con plazo de "
                + "recogida vigente), ENTREGADO y VENCIDO.", example = "2") int inProgressCount,
        @Schema(description = "Máximo de préstamos en curso.", example = "3") int limit,
        @Schema(description = "Tiene un préstamo VENCIDO sin devolver (o ENTREGADO con la fecha fin efectiva ya pasada); "
                + "mientras sea true no puede solicitar.", example = "false") boolean hasOverdueLoan) {}
