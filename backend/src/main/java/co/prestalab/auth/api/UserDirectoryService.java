package co.prestalab.auth.api;

import java.util.Collection;
import java.util.Map;

/**
 * Lo que otros modulos necesitan de las cuentas (ADR 0001, 1.4). La implementa {@code auth}; {@code loans} la usa para
 * serializar las solicitudes de un estudiante y para mostrar nombres.
 */
public interface UserDirectoryService {

    /**
     * Bloquea la fila de la cuenta activa ({@code SELECT ... FOR UPDATE}). Exige una transaccion abierta
     * ({@code MANDATORY}) para que el bloqueo dure lo que la operacion del llamador (orden de bloqueo: users, loans,
     * equipment). Si la cuenta ya no esta activa devuelve un snapshot con {@code active = false}.
     */
    StudentLockSnapshot lockStudentForUpdate(Long studentId);

    /**
     * Nombre y correo de las cuentas indicadas, incluidas las dadas de baja, en una sola consulta. Los ids que no
     * existen no aparecen en el resultado.
     */
    Map<Long, UserSummaryView> findSummaries(Collection<Long> userIds);
}
