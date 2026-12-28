-- PLAB-48 (PLAB-12, HU-01b; soporta SH-09, SH-10 y SH-12 sin migrar de nuevo): sesiones con refresh token rotativo.
-- Diseno: ADR 0001 D-19, D-20, D-22 y Anexo D.1; readme seccion 3.2 (refresh_tokens) e indices de la seccion 3.
--
-- Una fila por SESION: el token vigente se rota dentro de la misma fila (token_hash -> previous_token_hash), asi la
-- tabla crece con los inicios de sesion y no con cada renovacion. Ninguna fila se borra fisicamente.
--
--   * token_hash / previous_token_hash: SHA-256 en bruto (32 bytes). El token en claro nunca se guarda.
--   * expires_at: inactividad deslizante (30 min desde la ultima rotacion, sin superar session_expires_at).
--   * session_expires_at: vida maxima absoluta fijada al iniciar sesion segun el rol (ESTUDIANTE 1 h, ENCARGADO y
--     ADMIN 8 h). Las duraciones viven en configuracion; la columna guarda el instante resultante.
--   * revoked_at / revoke_reason / revoked_by: cierre de la sesion (logout, reutilizacion, baja, desplazamiento,
--     vencimiento o cierre por un ADMIN).
--   * active_user_id: columna generada para la SESION UNICA por usuario. MySQL no tiene indices unicos parciales;
--     vale user_id mientras la sesion esta abierta (sin revocar y sin borrado logico) y NULL despues. Un UNIQUE
--     admite muchos NULL, asi que cada usuario tiene a lo sumo una sesion abierta (uk_refresh_tokens_active_user).
--     Incluir deleted_at evita que una fila con borrado logico (que no se usa en los flujos) ocupe el lugar para
--     siempre sin que las consultas, que filtran deleted_at, la encuentren.
--   * created_at es el inicio de sesion y lo fija la aplicacion con el Clock (A-3), igual que session_expires_at.
--
-- Llaves foraneas ON DELETE/UPDATE RESTRICT (convencion de la seccion 3). Indices de cada FK:
--   user_id    -> idx_refresh_tokens_user_created (user_id, created_at): FK e historial de sesiones por usuario.
--   revoked_by -> idx_refresh_tokens_revoked_by.
-- No hay indice sobre expires_at: ninguna consulta lo necesita y asi la rotacion solo reescribe los dos unicos de hash.
--
-- Los CHECK estan escritos para no evaluar nunca UNKNOWN (MySQL acepta como valida una condicion NULL).

CREATE TABLE refresh_tokens (
    id                  BIGINT     NOT NULL AUTO_INCREMENT,
    user_id             BIGINT     NOT NULL,
    token_hash          BINARY(32) NOT NULL,
    previous_token_hash BINARY(32) NULL,
    rotation_count      INT        NOT NULL DEFAULT 0,
    expires_at          DATETIME   NOT NULL,
    session_expires_at  DATETIME   NOT NULL,
    last_rotated_at     DATETIME   NULL,
    revoked_at          DATETIME   NULL,
    revoke_reason       ENUM ('LOGOUT', 'REUSE_DETECTED', 'ACCOUNT_DISABLED', 'REPLACED', 'EXPIRED',
                              'CLOSED_BY_ADMIN') NULL,
    revoked_by          BIGINT     NULL,
    active_user_id      BIGINT GENERATED ALWAYS AS (
                            CASE WHEN revoked_at IS NULL AND deleted_at IS NULL THEN user_id END) STORED,
    created_at          DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME   NULL ON UPDATE CURRENT_TIMESTAMP,
    deleted_at          DATETIME   NULL,
    CONSTRAINT pk_refresh_tokens PRIMARY KEY (id),
    CONSTRAINT uk_refresh_tokens_token_hash UNIQUE (token_hash),
    CONSTRAINT uk_refresh_tokens_previous_hash UNIQUE (previous_token_hash),
    CONSTRAINT uk_refresh_tokens_active_user UNIQUE (active_user_id),
    INDEX idx_refresh_tokens_user_created (user_id, created_at),
    INDEX idx_refresh_tokens_revoked_by (revoked_by),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_refresh_tokens_revoked_by FOREIGN KEY (revoked_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    -- El token rotado nunca coincide con el vigente.
    CONSTRAINT chk_refresh_tokens_hash_distinct CHECK (
        previous_token_hash IS NULL OR previous_token_hash <> token_hash),
    -- Sin rotar: contador 0 y sin hash previo ni instante de rotacion. Rotada: contador > 0, ambos presentes y la
    -- ultima rotacion anterior al vencimiento que fijo.
    CONSTRAINT chk_refresh_tokens_rotation CHECK (
        (rotation_count = 0 AND previous_token_hash IS NULL AND last_rotated_at IS NULL)
        OR (rotation_count > 0 AND previous_token_hash IS NOT NULL AND last_rotated_at IS NOT NULL
            AND last_rotated_at < expires_at)),
    -- La expiracion deslizante nunca supera la vida maxima, y la vida maxima es posterior al inicio de sesion.
    CONSTRAINT chk_refresh_tokens_expiry CHECK (
        expires_at <= session_expires_at AND session_expires_at > created_at),
    -- revoked_at y revoke_reason van juntos; sin revocar no hay revoked_by. EXPIRED solo si ya vencio.
    -- CLOSED_BY_ADMIN exige revoked_by; revoked_by solo con CLOSED_BY_ADMIN o ACCOUNT_DISABLED (NULL si la baja se
    -- detecto en la renovacion, hecha fuera de la aplicacion).
    CONSTRAINT chk_refresh_tokens_revocation CHECK (
        (revoked_at IS NULL AND revoke_reason IS NULL AND revoked_by IS NULL)
        OR (revoked_at IS NOT NULL AND revoke_reason IS NOT NULL
            AND (revoke_reason <> 'EXPIRED' OR revoked_at >= expires_at)
            AND (revoke_reason <> 'CLOSED_BY_ADMIN' OR revoked_by IS NOT NULL)
            AND (revoked_by IS NULL OR revoke_reason IN ('CLOSED_BY_ADMIN', 'ACCOUNT_DISABLED'))))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
