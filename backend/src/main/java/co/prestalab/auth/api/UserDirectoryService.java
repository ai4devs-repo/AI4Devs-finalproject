package co.prestalab.auth.api;

import co.prestalab.shared.security.Role;
import java.util.Collection;
import java.util.List;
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

    /**
     * Ids de las cuentas activas (sin baja) con alguno de los roles indicados, por {@code id} ascendente, en una sola
     * consulta (usa {@code idx_users_role_deleted_at}). Sin roles devuelve una lista vacia. Lo usa {@code notifications}
     * para avisar a todos los ENCARGADO.
     */
    List<Long> findActiveIdsByRoles(Collection<Role> roles);

    /**
     * Ids de las cuentas activas (sin baja) con alguno de los correos indicados, en una sola consulta, indexados por
     * correo en minusculas. Los correos que no existen o estan dados de baja no aparecen. Es una lectura sin efectos;
     * la usa el sembrador de demostracion de {@code loans} para localizar las cuentas sin leer la tabla {@code users}.
     */
    Map<String, Long> findActiveIdsByEmails(Collection<String> emails);
}
