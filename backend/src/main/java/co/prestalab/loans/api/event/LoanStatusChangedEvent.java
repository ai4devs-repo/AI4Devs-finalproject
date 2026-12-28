package co.prestalab.loans.api.event;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Evento de dominio que {@code loans} publica con {@code ApplicationEventPublisher} dentro de la transaccion de cada
 * transicion de un prestamo (ADR 0001, D-5 y 1.3). {@code notifications} lo atendera con un {@code @EventListener}
 * sincrono (PLAB-64); hasta entonces nadie lo escucha.
 *
 * <p>Los estados y el motivo viajan como el nombre del enum ({@code SOLICITADO}, {@code RECHAZADO}...,
 * {@code NO_RECOGIDO}...) porque otros modulos no pueden depender de {@code loans.domain} (ArchitectureTest).
 * {@code fromStatus} es {@code null} en la creacion; {@code actorId} es {@code null} cuando actua el sistema;
 * {@code closureReason} y {@code effectiveEndDate} son {@code null} mientras no apliquen.
 */
public record LoanStatusChangedEvent(Long loanId, Long studentId, String fromStatus, String toStatus,
        String closureReason, Long actorId, LocalDateTime changedAt, LocalDate effectiveEndDate) {}
