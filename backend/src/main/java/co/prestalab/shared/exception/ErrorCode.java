package co.prestalab.shared.exception;

import java.text.MessageFormat;
import java.util.Locale;

/**
 * Catalogo completo de codigos de error (ADR 0001, 3.3). El {@code code} es estable y lo usa el frontend para decidir;
 * el texto es el de las historias de usuario. Los marcadores {@code {0}}, {@code {1}} se rellenan con los argumentos.
 */
public enum ErrorCode {
    VALIDATION_ERROR("La solicitud tiene datos inválidos"),
    MALFORMED_REQUEST("La solicitud no tiene un formato válido"),
    RETURN_QUANTITIES_MISMATCH("Las unidades indicadas no coinciden con las prestadas"),
    UNAUTHENTICATED("Debes iniciar sesión"),
    INVALID_CREDENTIALS("Credenciales inválidas"),
    SESSION_EXPIRED("Tu sesión expiró. Inicia sesión de nuevo"),
    SESSION_REPLACED("Tu sesión fue cerrada porque iniciaste sesión en otro lugar"),
    SESSION_INVALIDATED("Tu sesión ya no es válida. Inicia sesión de nuevo"),
    USER_NOT_FOUND("Usuario no encontrado"),
    NO_ACTIVE_SESSION("La cuenta no tiene sesión activa"),
    ACTIVE_SESSION_EXISTS("Ya tienes una sesión activa en otro lugar"),
    CANNOT_DEACTIVATE_SELF("No puedes darte de baja a ti mismo"),
    LAST_ADMIN("Debe existir al menos un administrador activo"),
    TOO_MANY_ATTEMPTS("Demasiados intentos. Inténtalo de nuevo más tarde"),
    INVALID_CRON_SECRET("No autorizado"),
    ACCESS_DENIED("Acceso denegado"),
    LOAN_NOT_FOUND("Préstamo no encontrado"),
    EQUIPMENT_NOT_FOUND("Equipo no encontrado"),
    NOTIFICATION_NOT_FOUND("Alerta no encontrada"),
    EMAIL_ALREADY_REGISTERED("Ya existe una cuenta asociada a ese correo"),
    INVENTORY_CODE_EXISTS("El código de inventario ya existe"),
    COMMITTED_UNITS("Hay {0} unidades comprometidas"),
    EQUIPMENT_HAS_ACTIVE_LOANS("El equipo tiene préstamos activos"),
    EQUIPMENT_UNAVAILABLE("Equipo no disponible"),
    INSUFFICIENT_UNITS("Unidades insuficientes"),
    LOAN_LIMIT_REACHED("Ya tienes 3 préstamos en curso"),
    STUDENT_BLOCKED("Podrás volver a solicitar el {0}"),
    OVERDUE_LOAN_PENDING("Tienes un préstamo vencido pendiente de devolución"),
    LOAN_NOT_PENDING("Solo se resuelven solicitudes pendientes"),
    LOAN_ALREADY_ENDED("La solicitud ya terminó"),
    LOAN_ALREADY_STARTED("La solicitud ya inició"),
    OUTSIDE_APPROVAL_HOURS("Las aprobaciones se hacen de 8:00 AM a 5:00 PM"),
    LOAN_NOT_APPROVED("Solo se entregan préstamos aprobados"),
    LOAN_NOT_STARTED("El préstamo aún no inicia"),
    SERVICE_NOT_STARTED("El servicio inicia a las 8:00 AM"),
    LOAN_NOT_DELIVERED("El préstamo no ha sido entregado"),
    LOAN_ALREADY_DELIVERED("El préstamo ya fue entregado"),
    LOAN_NOT_CANCELLABLE("El préstamo ya no se puede cancelar"),
    USER_HAS_LOANS_IN_PROGRESS("La cuenta tiene préstamos en curso"),
    CONCURRENT_MODIFICATION("Otra operación modificó este registro. Actualiza e intenta de nuevo"),
    DATA_CONFLICT("No se pudo guardar por un conflicto de datos"),
    INTERNAL_ERROR("Ocurrió un error inesperado. Código de referencia: {0}"),
    // Genericos de enrutamiento (no son mensajes de las historias).
    NOT_FOUND("Recurso no encontrado"),
    METHOD_NOT_ALLOWED("Método no permitido"),
    UNSUPPORTED_MEDIA_TYPE("Tipo de contenido no admitido");

    private final String template;

    ErrorCode(String template) {
        this.template = template;
    }

    /** Texto de la plantilla sin rellenar. */
    public String template() {
        return template;
    }

    /** Texto para la persona usuaria con los argumentos aplicados (los numeros se escriben sin separador de miles). */
    public String message(Object... args) {
        if (args == null || args.length == 0) {
            return template;
        }
        Object[] text = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            text[i] = String.valueOf(args[i]);
        }
        return new MessageFormat(template, Locale.forLanguageTag("es-CO")).format(text);
    }

    /** Segmento de la URL de {@code type}: {@code INSUFFICIENT_UNITS -> insufficient-units}. */
    public String slug() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
