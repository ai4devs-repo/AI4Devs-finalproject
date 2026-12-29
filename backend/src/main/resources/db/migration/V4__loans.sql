-- PLAB-56 (PLAB-14, HU-03; soporta HU-04, HU-05a a HU-05e, SH-01 a SH-07 sin migrar de nuevo): esquema completo de
-- prestamos del modulo loans. Plan tecnico de la entrega 2, A-6 y 3.5: se crea ya con todas las columnas, CHECK e
-- indices porque una migracion aplicada no se edita (R-6). loan_item_returns (PLAB-78), sanctions (SH-03) y
-- notifications (PLAB-63) llegan en migraciones propias.
-- Diseno: readme seccion 3 (loans, loan_items, loan_status_history, indices, "Disponibilidad y concurrencia" y
-- "Lecturas que no dependen de las tareas programadas"); ADR 0001 D-3, D-6, A-12, R-7 y Anexo C.
--
-- loans: solicitud de un estudiante y su ciclo de vida (7 estados).
--   * Hitos de una sola vez por prestamo en la propia fila (desnormalizacion 1 de la seccion 3): aprobacion
--     (approved_at, approved_by, pickup_deadline), entrega (delivered_at, delivered_by), devolucion (returned_at,
--     returned_by) y cierre (closed_at, closed_by, closure_reason, closure_note). *_by NULL = accion del sistema.
--   * pickup_deadline: plazo de recogida que calcula el servicio al aprobar (PA-26) y que ya no cambia.
--   * effective_end_date: fecha fin efectiva (PA-25) generada por el motor: GREATEST(end_date, DATE(delivered_at)),
--     NULL hasta la entrega (GREATEST con NULL es NULL). En JPA es de solo lectura.
--   * version: bloqueo optimista (@Version) de las transiciones, ademas del UPDATE condicional por estado (D-6).
--   * El nombre y el codigo del equipo NO se copian (3FN): se leen de equipment por id, que nunca se oculta (R-7).
--   * Todos los instantes (*_at y created_at) son hora local de America/Bogota tomada del Clock (A-3, S-1). DATETIME
--     sin fracciones: MySQL redondea los nanosegundos, asi que el servicio debe truncar a segundos antes de comparar.
-- loan_items: equipos y cantidades de cada solicitud (N:M loans-equipment). No cambian tras crear la solicitud.
-- loan_status_history: bitacora de solo insercion de cada transicion (D-6); changed_by NULL = sistema.
--
-- CHECK: cubren las reglas de una sola fila y estan escritos para no evaluar nunca UNKNOWN (MySQL acepta una
-- condicion NULL como valida): cada comparacion sobre una columna anulable va protegida con IS [NOT] NULL o CASE.
-- Lo que depende de "hoy" (no se admite CURDATE() en un CHECK) o de otras filas (limite de 3, disponibilidad, suma
-- de la devolucion) lo valida el servicio dentro de la transaccion. El horario de servicio (8:00 a 17:00) tambien es
-- del servicio: es un parametro de negocio.
--
-- Indices (columnas de igualdad primero y la de rango u orden al final; cada FK tiene un indice cuya primera
-- columna es la de la llave):
--   idx_loans_student_status_start (student_id, status, start_date): "Mis solicitudes", conteo de prestamos en curso
--     (limite de 3), bloqueo por VENCIDO o ENTREGADO atrasado y baja de cuentas; indice de fk_loans_student.
--   idx_loans_status_start (status, start_date): bandeja de solicitudes por resolver del encargado
--     (status = 'SOLICITADO' AND start_date >= hoy ORDER BY start_date), cierre "Sin resolver a tiempo", metricas y CSV.
--   idx_loans_status_pickup (status, pickup_deadline): cierre de no recogidos (status = 'APROBADO' AND
--     pickup_deadline <= ahora).
--   idx_loans_status_effective_end (status, effective_end_date): marcado de VENCIDO y alerta de proximo a vencer.
--   idx_loans_approved_by, _delivered_by, _returned_by, _closed_by: indices de las FK de actor.
--   uk_loan_items_loan_equipment (loan_id, equipment_id): un equipo una vez por solicitud; items de un prestamo o de
--     una pagina de prestamos (loan_id IN (...)); indice de fk_loan_items_loan.
--   idx_loan_items_equipment_loan (equipment_id, loan_id, quantity): disponibilidad de HU-03 y unidades comprometidas.
--     Para los equipos de la pagina se leen sus items solo desde el indice (cubriente) y se une loans por llave
--     primaria (eq_ref), donde se evaluan estado, fechas y pickup_deadline. Indice de fk_loan_items_equipment.
--   idx_loan_status_history_loan_changed (loan_id, changed_at): linea de tiempo ordenada; indice de la FK.
--   idx_loan_status_history_changed_by (changed_by): indice de la FK de actor.
--
-- Llaves foraneas ON DELETE/UPDATE RESTRICT (convencion de la seccion 3; sin CASCADE ni SET NULL, que ademas MySQL
-- no admite sobre columnas usadas en un CHECK). Ninguna fila se borra fisicamente: borrado logico con deleted_at,
-- aunque ningun flujo borra prestamos (S-9).

CREATE TABLE loans (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    student_id         BIGINT       NOT NULL,
    status             ENUM ('SOLICITADO', 'APROBADO', 'RECHAZADO', 'CANCELADO', 'ENTREGADO', 'VENCIDO', 'DEVUELTO')
                                    NOT NULL DEFAULT 'SOLICITADO',
    start_date         DATE         NOT NULL,
    end_date           DATE         NOT NULL,
    approved_at        DATETIME     NULL,
    approved_by        BIGINT       NULL,
    pickup_deadline    DATETIME     NULL,
    delivered_at       DATETIME     NULL,
    delivered_by       BIGINT       NULL,
    effective_end_date DATE GENERATED ALWAYS AS (GREATEST(end_date, DATE(delivered_at))) STORED,
    returned_at        DATETIME     NULL,
    returned_by        BIGINT       NULL,
    closed_at          DATETIME     NULL,
    closed_by          BIGINT       NULL,
    closure_reason     ENUM ('RECHAZO_MANUAL', 'NO_RECOGIDO', 'SIN_RESOLVER_A_TIEMPO', 'EQUIPO_DADO_DE_BAJA',
                             'CANCELACION_USUARIO') NULL,
    closure_note       VARCHAR(250) NULL,
    version            BIGINT       NOT NULL DEFAULT 0,
    created_at         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
    deleted_at         DATETIME     NULL,
    CONSTRAINT pk_loans PRIMARY KEY (id),
    INDEX idx_loans_student_status_start (student_id, status, start_date),
    INDEX idx_loans_status_start (status, start_date),
    INDEX idx_loans_status_pickup (status, pickup_deadline),
    INDEX idx_loans_status_effective_end (status, effective_end_date),
    INDEX idx_loans_approved_by (approved_by),
    INDEX idx_loans_delivered_by (delivered_by),
    INDEX idx_loans_returned_by (returned_by),
    INDEX idx_loans_closed_by (closed_by),
    CONSTRAINT fk_loans_student FOREIGN KEY (student_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_loans_approved_by FOREIGN KEY (approved_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_loans_delivered_by FOREIGN KEY (delivered_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_loans_returned_by FOREIGN KEY (returned_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_loans_closed_by FOREIGN KEY (closed_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    -- Rango de 1 a 7 dias, ambos incluidos (RN-04.2). "Inicio no anterior a hoy" lo valida el servicio.
    CONSTRAINT chk_loans_date_range CHECK (end_date >= start_date AND DATEDIFF(end_date, start_date) <= 6),
    -- La aprobacion se registra completa o no se registra (RN-05a.4).
    CONSTRAINT chk_loans_approval_fields CHECK (
        (approved_at IS NULL AND approved_by IS NULL AND pickup_deadline IS NULL)
        OR (approved_at IS NOT NULL AND approved_by IS NOT NULL AND pickup_deadline IS NOT NULL)),
    -- SOLICITADO sin aprobacion; APROBADO, ENTREGADO, VENCIDO y DEVUELTO con ella; RECHAZADO y CANCELADO, con o sin.
    CONSTRAINT chk_loans_approval_status CHECK (
        (status = 'SOLICITADO' AND approved_at IS NULL)
        OR (status IN ('APROBADO', 'ENTREGADO', 'VENCIDO', 'DEVUELTO') AND approved_at IS NOT NULL)
        OR status IN ('RECHAZADO', 'CANCELADO')),
    -- Entrega registrada (fecha, hora y encargado, RN-05b.2) si y solo si el estado es ENTREGADO, VENCIDO o DEVUELTO.
    CONSTRAINT chk_loans_delivery CHECK (
        (status IN ('ENTREGADO', 'VENCIDO', 'DEVUELTO') AND delivered_at IS NOT NULL AND delivered_by IS NOT NULL)
        OR (status NOT IN ('ENTREGADO', 'VENCIDO', 'DEVUELTO') AND delivered_at IS NULL AND delivered_by IS NULL)),
    -- Devolucion registrada si y solo si el estado es DEVUELTO (RN-05c.5).
    CONSTRAINT chk_loans_return CHECK (
        (status = 'DEVUELTO' AND returned_at IS NOT NULL AND returned_by IS NOT NULL)
        OR (status <> 'DEVUELTO' AND returned_at IS NULL AND returned_by IS NULL)),
    -- Cierre (instante y motivo) si y solo si el estado es RECHAZADO o CANCELADO; fuera de ellos, nada de cierre.
    CONSTRAINT chk_loans_closure CHECK (
        (status IN ('RECHAZADO', 'CANCELADO') AND closed_at IS NOT NULL AND closure_reason IS NOT NULL)
        OR (status NOT IN ('RECHAZADO', 'CANCELADO') AND closed_at IS NULL AND closed_by IS NULL
            AND closure_reason IS NULL AND closure_note IS NULL)),
    -- Forma de cada motivo (RN-05a.2, RN-02b.3, RN-05a.11, RN-05e.1, RN-SH07.5):
    --   CANCELACION_USUARIO: CANCELADO por el titular, con o sin aprobacion previa; nota opcional y no vacia.
    --   RECHAZO_MANUAL: RECHAZADO sin aprobacion (un APROBADO no se rechaza, RN-05a.1), con actor y nota de 10 a 250
    --     caracteres sin contar espacios de los extremos (el servicio guarda el texto ya recortado).
    --   EQUIPO_DADO_DE_BAJA: RECHAZADO sin aprobacion, con el encargado de la baja (S-7) y sin nota.
    --   SIN_RESOLVER_A_TIEMPO: RECHAZADO sin aprobacion por el sistema (closed_by NULL), sin nota.
    --   NO_RECOGIDO: RECHAZADO con aprobacion previa por el sistema, sin nota.
    CONSTRAINT chk_loans_closure_reason CHECK (
        closure_reason IS NULL
        OR (closure_reason = 'CANCELACION_USUARIO' AND status = 'CANCELADO' AND closed_by IS NOT NULL
            AND (closure_note IS NULL OR CHAR_LENGTH(TRIM(closure_note)) > 0))
        OR (closure_reason = 'RECHAZO_MANUAL' AND status = 'RECHAZADO' AND approved_at IS NULL
            AND closed_by IS NOT NULL AND closure_note IS NOT NULL AND CHAR_LENGTH(TRIM(closure_note)) >= 10)
        OR (closure_reason = 'EQUIPO_DADO_DE_BAJA' AND status = 'RECHAZADO' AND approved_at IS NULL
            AND closed_by IS NOT NULL AND closure_note IS NULL)
        OR (closure_reason = 'SIN_RESOLVER_A_TIEMPO' AND status = 'RECHAZADO' AND approved_at IS NULL
            AND closed_by IS NULL AND closure_note IS NULL)
        OR (closure_reason = 'NO_RECOGIDO' AND status = 'RECHAZADO' AND approved_at IS NOT NULL
            AND closed_by IS NULL AND closure_note IS NULL)),
    -- Orden de los hitos (cada parte se aplica solo si su hito existe):
    --   aprobacion no posterior al dia de inicio (RN-05a.8, RN-05a.11) y plazo posterior a ella y no anterior al
    --     inicio (el plazo puede sobrepasar end_date, RN-05a.12);
    --   entrega dentro del plazo, desde la aprobacion y no antes del dia de inicio (RN-05b.3);
    --   devolucion no anterior a la entrega; cierre no anterior a la aprobacion.
    CONSTRAINT chk_loans_timeline CHECK (
        (approved_at IS NULL
            OR (pickup_deadline IS NOT NULL AND pickup_deadline >= approved_at
                AND DATE(pickup_deadline) >= start_date AND DATE(approved_at) <= start_date))
        AND (delivered_at IS NULL
            OR (approved_at IS NOT NULL AND pickup_deadline IS NOT NULL AND delivered_at >= approved_at
                AND delivered_at < pickup_deadline AND DATE(delivered_at) >= start_date))
        AND (returned_at IS NULL OR (delivered_at IS NOT NULL AND returned_at >= delivered_at))
        AND (closed_at IS NULL OR approved_at IS NULL OR closed_at >= approved_at)),
    -- Cada cierre ocurre en su ventana (A-12): lo que las lecturas ya tratan como cerrado por reloj no se cierra con
    -- otro motivo. NO_RECOGIDO desde el plazo (RN-05e.5); SIN_RESOLVER_A_TIEMPO desde el dia siguiente al inicio;
    -- rechazo manual, baja del equipo y cancelacion de una SOLICITADO hasta el dia de inicio incluido; cancelacion de
    -- un APROBADO antes de que venza el plazo (A-18).
    CONSTRAINT chk_loans_closure_timing CHECK (
        closure_reason IS NULL
        OR (closed_at IS NOT NULL AND (
               (closure_reason = 'NO_RECOGIDO' AND pickup_deadline IS NOT NULL AND closed_at >= pickup_deadline)
            OR (closure_reason = 'SIN_RESOLVER_A_TIEMPO' AND DATE(closed_at) > start_date)
            OR (closure_reason IN ('RECHAZO_MANUAL', 'EQUIPO_DADO_DE_BAJA') AND DATE(closed_at) <= start_date)
            OR (closure_reason = 'CANCELACION_USUARIO' AND approved_at IS NULL AND DATE(closed_at) <= start_date)
            OR (closure_reason = 'CANCELACION_USUARIO' AND approved_at IS NOT NULL AND pickup_deadline IS NOT NULL
                AND closed_at < pickup_deadline)))),
    CONSTRAINT chk_loans_version CHECK (version >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE loan_items (
    id           BIGINT   NOT NULL AUTO_INCREMENT,
    loan_id      BIGINT   NOT NULL,
    equipment_id BIGINT   NOT NULL,
    quantity     INT      NOT NULL,
    created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME NULL ON UPDATE CURRENT_TIMESTAMP,
    deleted_at   DATETIME NULL,
    CONSTRAINT pk_loan_items PRIMARY KEY (id),
    CONSTRAINT uk_loan_items_loan_equipment UNIQUE (loan_id, equipment_id),
    INDEX idx_loan_items_equipment_loan (equipment_id, loan_id, quantity),
    CONSTRAINT fk_loan_items_loan FOREIGN KEY (loan_id) REFERENCES loans (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_loan_items_equipment FOREIGN KEY (equipment_id) REFERENCES equipment (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    -- RN-04.1: cada equipo con cantidad mayor o igual a 1.
    CONSTRAINT chk_loan_items_quantity CHECK (quantity >= 1)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE loan_status_history (
    id          BIGINT   NOT NULL AUTO_INCREMENT,
    loan_id     BIGINT   NOT NULL,
    from_status ENUM ('SOLICITADO', 'APROBADO', 'RECHAZADO', 'CANCELADO', 'ENTREGADO', 'VENCIDO', 'DEVUELTO') NULL,
    to_status   ENUM ('SOLICITADO', 'APROBADO', 'RECHAZADO', 'CANCELADO', 'ENTREGADO', 'VENCIDO', 'DEVUELTO') NOT NULL,
    changed_by  BIGINT   NULL,
    changed_at  DATETIME NOT NULL,
    created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME NULL ON UPDATE CURRENT_TIMESTAMP,
    deleted_at  DATETIME NULL,
    CONSTRAINT pk_loan_status_history PRIMARY KEY (id),
    INDEX idx_loan_status_history_loan_changed (loan_id, changed_at),
    INDEX idx_loan_status_history_changed_by (changed_by),
    CONSTRAINT fk_loan_status_history_loan FOREIGN KEY (loan_id) REFERENCES loans (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_loan_status_history_changed_by FOREIGN KEY (changed_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    -- Solo las transiciones del diagrama de estados (readme 3.1): NULL -> SOLICITADO (creacion);
    -- SOLICITADO -> APROBADO | RECHAZADO | CANCELADO; APROBADO -> ENTREGADO | RECHAZADO | CANCELADO;
    -- ENTREGADO -> VENCIDO | DEVUELTO; VENCIDO -> DEVUELTO. RECHAZADO, CANCELADO y DEVUELTO son finales.
    -- CASE con ELSE 0 para que un from_status NULL nunca deje la condicion en UNKNOWN.
    CONSTRAINT chk_loan_status_history_transition CHECK (
        CASE
            WHEN from_status IS NULL THEN to_status = 'SOLICITADO'
            WHEN from_status = 'SOLICITADO' THEN to_status IN ('APROBADO', 'RECHAZADO', 'CANCELADO')
            WHEN from_status = 'APROBADO' THEN to_status IN ('ENTREGADO', 'RECHAZADO', 'CANCELADO')
            WHEN from_status = 'ENTREGADO' THEN to_status IN ('VENCIDO', 'DEVUELTO')
            WHEN from_status = 'VENCIDO' THEN to_status = 'DEVUELTO'
            ELSE 0
        END = 1)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
