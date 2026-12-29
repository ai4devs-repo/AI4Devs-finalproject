package co.prestalab.auth.entity;

import co.prestalab.shared.entity.BaseEntity;
import co.prestalab.shared.security.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.Locale;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLDelete;

/**
 * Cuenta de usuario (tabla {@code users}, migracion V1). Una cuenta tiene un solo rol y no cambia de rol.
 *
 * <p>Borrado logico: la baja es {@link #softDelete(java.time.Clock)} con el reloj de la aplicacion. Sin
 * {@code @SQLRestriction} (ADR 0001, R-7): los prestamos y el historial referencian cuentas dadas de baja por id,
 * asi que los repositorios filtran {@code deleted_at} de forma explicita. {@code @SQLDelete} es solo una red de
 * seguridad: si alguien llegara a eliminar la entidad, se convierte en baja logica y nunca en borrado fisico.
 *
 * <p>El correo se guarda recortado y en minusculas; {@code uk_users_email} (colacion {@code utf8mb4_0900_ai_ci})
 * lo hace unico sin distinguir mayusculas, incluidas las cuentas dadas de baja (RN-01a.2).
 */
@Entity
@Table(name = "users")
@SQLDelete(sql = "UPDATE users SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND deleted_at IS NULL")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseEntity {

    public static final int FULL_NAME_MAX_LENGTH = 120;
    public static final int EMAIL_MAX_LENGTH = 150;
    public static final int PASSWORD_HASH_MAX_LENGTH = 100;

    @Column(name = "full_name", nullable = false, length = FULL_NAME_MAX_LENGTH)
    private String fullName;

    @Column(name = "email", nullable = false, length = EMAIL_MAX_LENGTH, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false, length = PASSWORD_HASH_MAX_LENGTH)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, updatable = false)
    private Role role;

    private User(String fullName, String email, String passwordHash, Role role) {
        this.fullName = requireText(fullName, "fullName").trim();
        this.email = normalizeEmail(email);
        this.passwordHash = requireText(passwordHash, "passwordHash");
        this.role = Objects.requireNonNull(role, "role");
    }

    /** Cuenta creada por el registro publico: siempre ESTUDIANTE (RN-01a.4). Recibe el hash, nunca la contrasena. */
    public static User registerStudent(String fullName, String email, String passwordHash) {
        return new User(fullName, email, passwordHash, Role.ESTUDIANTE);
    }

    /** Cuenta provista por la institucion (sembradores y arranque del primer ADMIN, ADR 2.6.8 y 2.8). */
    public static User provision(String fullName, String email, String passwordHash, Role role) {
        return new User(fullName, email, passwordHash, role);
    }

    /** Forma canonica del correo usada al guardar y al buscar: recortado y en minusculas. */
    public static String normalizeEmail(String email) {
        return requireText(email, "email").trim().toLowerCase(Locale.ROOT);
    }

    public boolean isActive() {
        return !isDeleted();
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " es obligatorio");
        }
        return value;
    }
}
