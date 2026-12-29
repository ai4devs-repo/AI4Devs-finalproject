-- PLAB-44 (HU-01a, HU-01b): cuentas de usuario del modulo auth.
-- Diseno: readme seccion 3.2 (users) y ADR 0001 Anexo C/D. Alcance de esta migracion: columnas base.
-- Las columnas de intentos fallidos (failed_login_attempts, login_locked_until, last_failed_login_at; SH-11)
-- y la de baja de cuentas (deactivated_by; SH-08) llegan con sus historias en migraciones posteriores.
--
-- Convenciones:
--   * utf8mb4_0900_ai_ci: uk_users_email no distingue mayusculas ni tildes (Ana@ y ana@ chocan).
--   * uk_users_email incluye las cuentas dadas de baja (RN-01a.2): un correo no se reutiliza.
--   * Borrado logico con deleted_at (sin reactivacion). Ninguna fila se borra fisicamente.
--   * idx_users_role_deleted_at: destinatarios activos por rol y conteo de ADMIN activos (LAST_ADMIN).

CREATE TABLE users (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    full_name     VARCHAR(120) NOT NULL,
    email         VARCHAR(150) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role          ENUM ('ESTUDIANTE', 'ENCARGADO', 'ADMIN') NOT NULL DEFAULT 'ESTUDIANTE',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
    deleted_at    DATETIME     NULL,
    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT chk_users_full_name_not_blank CHECK (CHAR_LENGTH(TRIM(full_name)) > 0),
    CONSTRAINT chk_users_email_not_blank CHECK (CHAR_LENGTH(TRIM(email)) > 0),
    CONSTRAINT chk_users_password_hash_not_blank CHECK (CHAR_LENGTH(password_hash) > 0),
    INDEX idx_users_role_deleted_at (role, deleted_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
