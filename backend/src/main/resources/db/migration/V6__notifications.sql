-- PLAB-63 (PLAB-16, H-Alertas; soporta SH-02 y SH-06 sin migrar de nuevo): alertas dentro de la aplicacion.
-- Diseno: plan tecnico de la entrega 3, 2.1, y readme seccion 3 (notifications, relaciones e indices).
--
-- notifications: una fila por destinatario, prestamo y tipo de alerta.
--   * notification_type admite ya los 4 tipos. PLAB-16 solo emite NO_RECOGIDO y SIN_RESOLVER_A_TIEMPO;
--     PRESTAMO_VENCIDO y PROXIMO_A_VENCER llegan con SH-02 y SH-06.
--   * read_at: NULL = no leida. closed_at: NULL = abierta (cierre automatico, RN-SH02.5 y RN-SH06.5).
--   * No copia contenido del prestamo: equipo, fechas, cantidad y motivo se leen de loans.
--   * created_at lo pasa el servicio desde el Clock (America/Bogota); el DEFAULT es solo una red de seguridad.
--
-- Indices:
--   * uk_notifications_recipient_loan_type: idempotencia (repetir el evento no duplica la alerta). Incluye las filas
--     con borrado logico. Su primera columna sirve ademas a fk_notifications_recipient.
--   * idx_notifications_recipient_open: bandeja y contador de no leidas (recipient_id = ? AND closed_at IS NULL AND
--     read_at IS NULL ORDER BY created_at DESC) sin ordenar en memoria.
--   * idx_notifications_loan_type: cierre automatico por prestamo y tipo; indice de fk_notifications_loan.
--
-- Llaves foraneas ON DELETE/UPDATE RESTRICT (convencion de la seccion 3). Borrado logico con deleted_at.

CREATE TABLE notifications (
    id                BIGINT   NOT NULL AUTO_INCREMENT,
    recipient_id      BIGINT   NOT NULL,
    loan_id           BIGINT   NOT NULL,
    notification_type ENUM ('PRESTAMO_VENCIDO', 'PROXIMO_A_VENCER', 'NO_RECOGIDO', 'SIN_RESOLVER_A_TIEMPO') NOT NULL,
    read_at           DATETIME NULL,
    closed_at         DATETIME NULL,
    created_at        DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        DATETIME NULL ON UPDATE CURRENT_TIMESTAMP,
    deleted_at        DATETIME NULL,
    CONSTRAINT pk_notifications PRIMARY KEY (id),
    CONSTRAINT uk_notifications_recipient_loan_type UNIQUE (recipient_id, loan_id, notification_type),
    INDEX idx_notifications_recipient_open (recipient_id, closed_at, read_at, created_at),
    INDEX idx_notifications_loan_type (loan_id, notification_type),
    CONSTRAINT fk_notifications_recipient FOREIGN KEY (recipient_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_notifications_loan FOREIGN KEY (loan_id) REFERENCES loans (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
