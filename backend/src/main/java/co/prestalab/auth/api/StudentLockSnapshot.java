package co.prestalab.auth.api;

/**
 * Resultado de bloquear la fila de un estudiante (ADR 0001, 1.4). {@code active} es {@code false} si la cuenta se dio
 * de baja (o no existe) mientras la peticion esperaba el bloqueo: quien llama debe rechazar la operacion y no crear nada.
 * {@code fullName} es {@code null} cuando la cuenta no esta activa.
 */
public record StudentLockSnapshot(Long id, String fullName, boolean active) {}
