-- PLAB-52 (PLAB-13, HU-02a): equipos de EJEMPLO del catalogo. No es esquema ni dato de referencia.
-- Ubicacion classpath:db/seed: Flyway solo la carga con los perfiles dev y demo (ADR 0001 2.8 y Anexo C); en prod sin
-- demo no se aplica. Las categorias de referencia viven en V3__catalog.sql.
--
-- Repetible e idempotente: solo inserta los codigos que faltan (NOT EXISTS por inventory_code, que es unico incluso
-- con bajas), nunca actualiza ni borra. Si un equipo de ejemplo se edita o se da de baja desde la aplicacion, se
-- respeta. Si este archivo cambia, Flyway lo vuelve a ejecutar y solo anade lo nuevo.
--
-- Catalogo de ejemplo (readme 0.4): 9 equipos con 1 a 5 unidades en las 3 categorias, 8 activos y 1 ya dado de baja
-- (DEMO-CMP-003, con deleted_at: lo referencia el prestamo historico "Equipo dado de baja" y no aparece en el
-- catalogo ni en el inventario). Uno activo en MANTENIMIENTO ("No disponible") y otro con una sola unidad para la
-- competencia por la ultima unidad. Los codigos usan el prefijo
-- DEMO- para no chocar con los que crean las pruebas E2E (codigo unico por ejecucion, A-7 del plan de la entrega 2).

INSERT INTO equipment (inventory_code, name, description, category_id, total_units, status, deleted_at)
SELECT d.inventory_code, d.name, d.description, c.id, d.total_units, d.status, d.deleted_at
FROM (
    SELECT 'DEMO-CMP-001' AS inventory_code, 'Portátil Dell Latitude 5440' AS name,
           'Portátil de 14 pulgadas con cargador' AS description, 'Cómputo' AS category_name,
           5 AS total_units, 'DISPONIBLE' AS status, CAST(NULL AS DATETIME) AS deleted_at
    UNION ALL
    SELECT 'DEMO-CMP-002', 'Tableta Samsung Galaxy Tab S9', 'Tableta con lápiz óptico', 'Cómputo', 3, 'DISPONIBLE', NULL
    UNION ALL
    SELECT 'DEMO-AV-001', 'Cámara Sony Alpha a6400', 'Cámara sin espejo con lente 16-50 mm', 'Audiovisual', 2,
           'DISPONIBLE', NULL
    UNION ALL
    SELECT 'DEMO-AV-002', 'Proyector Epson PowerLite', 'Proyector portátil con cable HDMI', 'Audiovisual', 1,
           'DISPONIBLE', NULL
    UNION ALL
    SELECT 'DEMO-AV-003', 'Micrófono inalámbrico Shure', 'Kit de micrófono de solapa y receptor', 'Audiovisual', 4,
           'MANTENIMIENTO', NULL
    UNION ALL
    SELECT 'DEMO-LAB-001', 'Osciloscopio digital Rigol', 'Osciloscopio de 4 canales y 50 MHz', 'Laboratorio', 3,
           'DISPONIBLE', NULL
    UNION ALL
    SELECT 'DEMO-LAB-002', 'Multímetro Fluke 117', 'Multímetro digital con puntas de prueba', 'Laboratorio', 5,
           'DISPONIBLE', NULL
    UNION ALL
    SELECT 'DEMO-LAB-003', 'Microscopio óptico Olympus CX23', 'Microscopio binocular con iluminación LED',
           'Laboratorio', 2, 'DISPONIBLE', NULL
    UNION ALL
    SELECT 'DEMO-CMP-003', 'Portátil HP ProBook 450 (dado de baja)', 'Equipo retirado del inventario', 'Cómputo', 2,
           'DISPONIBLE', CURRENT_TIMESTAMP
) AS d
JOIN categories c ON c.name = d.category_name AND c.deleted_at IS NULL
WHERE NOT EXISTS (SELECT 1 FROM equipment e WHERE e.inventory_code = d.inventory_code);
