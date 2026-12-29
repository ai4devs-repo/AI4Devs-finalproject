-- PLAB-78 (PLAB-21, HU-05c; soporta HU-05d sin migrar de nuevo): resultado de la devolucion por equipo y estado.
-- Plan tecnico de la entrega 2, 3.5 (orden 5) y ajuste A-10 / P-E2-6: la columna item_condition admite ya los 4
-- estados de PA-6 (BUENO, CON_DESPERFECTOS, DANADO, PERDIDO) para que PLAB-22 no necesite un ALTER. Hasta PLAB-22 el
-- enum de Java (loans.domain.ReturnCondition) tiene solo BUENO y CON_DESPERFECTOS, asi que la API rechaza DANADO y
-- PERDIDO con 400 MALFORMED_REQUEST antes de llegar aqui.
-- Diseno: readme seccion 3 (loan_item_returns, relaciones e indices) y supuestos S-5 y S-9.
--
-- loan_item_returns: una fila por cada estado con al menos una unidad de cada loan_item (0..4 filas por item).
--   * Solo insercion: la escribe el servicio de devolucion en la misma transaccion que pasa el prestamo a DEVUELTO
--     (bloqueo del prestamo, UPDATE condicional por estado y @Version de loans, D-6). Por eso no lleva version propia.
--   * item_condition: `condition` es palabra reservada en MySQL; de ahi el prefijo. Valores sin tilde (DANADO; la
--     interfaz muestra "DAÑADO"). Anadir un valor al final de un ENUM es un ALTER sin copia de tabla, pero aqui no
--     hara falta.
--   * notes: observacion de la linea (equipo + estado), maximo 500 caracteres (S-5). Obligatoria en CON_DESPERFECTOS,
--     DANADO y PERDIDO (RN-05c.3, RN-05d.1); opcional en BUENO. El servicio guarda el texto recortado o NULL.
--   * Lo que depende de otras filas lo valida el servicio dentro de la transaccion (un CHECK no puede sumar filas ni
--     leer otra tabla): que la suma de las filas de un item iguale loan_items.quantity (RN-05c.2), que el prestamo este
--     ENTREGADO o VENCIDO (RN-05c.1) y que DANADO o PERDIDO resten de equipment.total_units (RN-05d.2, PLAB-22).
--
-- CHECK escritos para no evaluar nunca UNKNOWN (MySQL acepta una condicion NULL como valida): item_condition y
-- quantity son NOT NULL y notes se trata con CASE ... IS NULL.
--
-- Indices: uk_loan_item_returns_item_condition (loan_item_id, item_condition) es a la vez el unico de "una fila por
-- estado" y el indice de fk_loan_item_returns_loan_item (primera columna = la de la llave). Sirve la lectura en bloque
-- de las devoluciones de los items de un prestamo o de una pagina (loan_item_id IN (...) ORDER BY loan_item_id,
-- item_condition) sin ordenar en memoria: un ENUM se ordena por su posicion (BUENO, CON_DESPERFECTOS, DANADO,
-- PERDIDO) y InnoDB anade el id al final del indice secundario.
--
-- Llave foranea ON DELETE/UPDATE RESTRICT (convencion de la seccion 3; sin CASCADE ni SET NULL). Ninguna fila se
-- borra fisicamente: borrado logico con deleted_at, aunque ningun flujo borra devoluciones (S-9).

CREATE TABLE loan_item_returns (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    loan_item_id   BIGINT       NOT NULL,
    item_condition ENUM ('BUENO', 'CON_DESPERFECTOS', 'DANADO', 'PERDIDO') NOT NULL,
    quantity       INT          NOT NULL,
    notes          VARCHAR(500) NULL,
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
    deleted_at     DATETIME     NULL,
    CONSTRAINT pk_loan_item_returns PRIMARY KEY (id),
    CONSTRAINT uk_loan_item_returns_item_condition UNIQUE (loan_item_id, item_condition),
    CONSTRAINT fk_loan_item_returns_loan_item FOREIGN KEY (loan_item_id) REFERENCES loan_items (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    -- Unidades en ese estado, al menos 1: un estado sin unidades no tiene fila (RN-05c.2).
    CONSTRAINT chk_loan_item_returns_quantity CHECK (quantity >= 1),
    -- Observacion obligatoria y no vacia fuera de BUENO (RN-05c.3, RN-05d.1, S-5); en BUENO, opcional y no vacia.
    CONSTRAINT chk_loan_item_returns_notes CHECK (
        CASE
            WHEN notes IS NULL THEN item_condition = 'BUENO'
            ELSE CHAR_LENGTH(TRIM(notes)) > 0
        END = 1)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
