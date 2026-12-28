-- PLAB-52 (PLAB-13, HU-02a; soporta HU-02b, HU-03, HU-05d y SH-05 sin migrar de nuevo): catalogo del modulo catalog.
-- Diseno: readme seccion 3.2 (categories, equipment) e indices de la seccion 3; ADR 0001 2.8, Anexo C y R-7.
--
-- categories: clasificacion del catalogo. Solo se cargan por migracion (S-3, A-5 del ADR): no hay endpoint de
--   gestion. Las categorias de referencia las necesita tambien produccion, asi que van aqui y no en classpath:db/seed
--   (ADR 2.8). Los equipos de ejemplo NO son referencia: van en db/seed/R__demo_catalog.sql (solo dev y demo).
-- equipment: tipo de equipo con su numero de unidades.
--   * inventory_code: unico en todo el catalogo, incluidos los equipos dados de baja (RN-02a.2). Con la colacion
--     utf8mb4_0900_ai_ci el unico no distingue mayusculas ni tildes (LAB-001 y lab-001 chocan).
--   * total_units >= 0: el minimo de 1 al crear o editar (RN-02a.3) lo valida el servicio, porque una devolucion
--     DANADO o PERDIDO puede dejarlo en 0 (RN-05d.3).
--   * status: DISPONIBLE o MANTENIMIENTO (RN-02a.4). La baja no es un estado: es deleted_at (RN-02b.1).
--   * version: bloqueo optimista (@Version) para ediciones concurrentes desde la interfaz.
--
-- Indices (busqueda con disponibilidad de HU-03 e inventario de HU-02a; consultas con deleted_at IS NULL explicito,
-- sin @SQLRestriction, ADR R-7):
--   idx_equipment_deleted_at_name (deleted_at, name): catalogo sin filtro de categoria. "deleted_at IS NULL" es acceso
--     ref y las filas salen ordenadas por nombre, asi que ORDER BY name LIMIT 12 no ordena en memoria. El LIKE
--     '%texto%' (RN-03.1) no puede usar el B-tree para buscar, pero se evalua sobre el indice (index condition
--     pushdown) y el COUNT de la paginacion es solo de indice.
--   idx_equipment_category_deleted_at_name (category_id, deleted_at, name): filtro por categoria exacta (RN-03.1)
--     ordenado por nombre; tambien es el indice de la FK fk_equipment_category (primera columna category_id).
--   uk_equipment_inventory_code: codigo duplicado al crear o editar y busqueda u orden por codigo en el inventario.
--   uk_categories_name: lista de categorias ordenada por nombre y nombre unico.
-- La disponibilidad (retenidas por equipo) se calcula en loans con idx_loan_items_equipment_loan (V4, PLAB-56) para
-- los ids de la pagina en una sola consulta; aqui no hace falta ningun indice adicional.
--
-- Llaves foraneas ON DELETE/UPDATE RESTRICT (convencion de la seccion 3). Ninguna fila se borra fisicamente.
-- Los CHECK estan escritos para no evaluar nunca UNKNOWN (todas sus columnas son NOT NULL).

CREATE TABLE categories (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    name        VARCHAR(80)  NOT NULL,
    description VARCHAR(255) NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
    deleted_at  DATETIME     NULL,
    CONSTRAINT pk_categories PRIMARY KEY (id),
    CONSTRAINT uk_categories_name UNIQUE (name),
    CONSTRAINT chk_categories_name_not_blank CHECK (CHAR_LENGTH(TRIM(name)) > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE equipment (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    inventory_code VARCHAR(30)  NOT NULL,
    name           VARCHAR(120) NOT NULL,
    description    VARCHAR(500) NULL,
    category_id    BIGINT       NOT NULL,
    total_units    INT          NOT NULL,
    status         ENUM ('DISPONIBLE', 'MANTENIMIENTO') NOT NULL DEFAULT 'DISPONIBLE',
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
    deleted_at     DATETIME     NULL,
    CONSTRAINT pk_equipment PRIMARY KEY (id),
    CONSTRAINT uk_equipment_inventory_code UNIQUE (inventory_code),
    INDEX idx_equipment_deleted_at_name (deleted_at, name),
    INDEX idx_equipment_category_deleted_at_name (category_id, deleted_at, name),
    CONSTRAINT fk_equipment_category FOREIGN KEY (category_id) REFERENCES categories (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_equipment_inventory_code_not_blank CHECK (CHAR_LENGTH(TRIM(inventory_code)) > 0),
    CONSTRAINT chk_equipment_name_not_blank CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    -- Puede llegar a 0 solo por devoluciones DANADO o PERDIDO (RN-05d.3); nunca negativo.
    CONSTRAINT chk_equipment_total_units CHECK (total_units >= 0),
    CONSTRAINT chk_equipment_version CHECK (version >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

-- Categorias de referencia (S-3; ADR 2.8 y readme 0.4). Se aplican en todos los perfiles, tambien en prod.
-- Anadir o renombrar una categoria es una migracion nueva (las aplicadas no se editan).
INSERT INTO categories (name, description) VALUES
    ('Cómputo', 'Portátiles, tabletas y accesorios de cómputo'),
    ('Audiovisual', 'Cámaras, proyectores, trípodes y equipos de audio y video'),
    ('Laboratorio', 'Instrumentos y equipos de laboratorio');
