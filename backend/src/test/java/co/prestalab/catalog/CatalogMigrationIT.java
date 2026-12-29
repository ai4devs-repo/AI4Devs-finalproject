package co.prestalab.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.catalog.domain.EquipmentStatus;
import co.prestalab.catalog.entity.Category;
import co.prestalab.catalog.entity.Equipment;
import co.prestalab.catalog.repository.CategoryRepository;
import co.prestalab.catalog.repository.EquipmentRepository;
import co.prestalab.support.AbstractMySqlIT;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PLAB-52: migracion V3__catalog.sql y semillas de ejemplo R__demo_catalog.sql contra MySQL 8 real (Flyway +
 * ddl-auto=validate), mapeo de {@link Category} y {@link Equipment} y consultas de los repositorios.
 *
 * <p>Base compartida y sin borrar datos: cada prueba crea equipos con codigo y nombre unicos sobre las categorias de
 * referencia, y lo que toca datos de referencia (baja de una categoria) corre en una transaccion que se revierte. El
 * camino de {@code prod} sin {@code demo} y los planes de ejecucion se prueban en una base aislada del mismo
 * contenedor.
 */
@SpringBootTest
@ActiveProfiles("dev")
class CatalogMigrationIT extends AbstractMySqlIT {

    private static final List<String> REFERENCE_CATEGORIES = List.of("Audiovisual", "Cómputo", "Laboratorio");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private CategoryRepository categories;

    @Autowired
    private EquipmentRepository equipment;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private Clock clock;

    @Autowired
    private FlywayProperties flywayProperties;

    @PersistenceContext
    private EntityManager em;

    // ---------------------------------------------------------------- esquema

    @Test
    void flywayAppliedV3AndTheDemoSeedInTheDevProfile() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '3' "
                + "AND script = 'V3__catalog.sql' AND success = 1", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version IS NULL "
                + "AND script = 'R__demo_catalog.sql' AND success = 1", Integer.class)).isEqualTo(1);
    }

    @Test
    void tablesAreInnoDbWithUtf8mb4AccentAndCaseInsensitiveCollation() {
        List<Map<String, Object>> tables = jdbc.queryForList("SELECT TABLE_NAME, ENGINE, TABLE_COLLATION "
                + "FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME IN ('categories', 'equipment') ORDER BY TABLE_NAME");

        assertThat(tables).extracting(r -> r.get("TABLE_NAME") + ":" + r.get("ENGINE") + ":" + r.get("TABLE_COLLATION"))
                .containsExactly("categories:InnoDB:utf8mb4_0900_ai_ci", "equipment:InnoDB:utf8mb4_0900_ai_ci");
    }

    @Test
    void categoriesColumnsMatchTheDataModel() {
        Map<String, Map<String, Object>> columns = columns("categories");

        assertThat(columns).hasSize(6);
        assertColumn(columns, "id", "bigint", "NO");
        assertThat(columns.get("id").get("EXTRA")).isEqualTo("auto_increment");
        assertColumn(columns, "name", "varchar(80)", "NO");
        assertColumn(columns, "description", "varchar(255)", "YES");
        assertAuditColumns(columns);
    }

    @Test
    void equipmentColumnsMatchTheDataModel() {
        Map<String, Map<String, Object>> columns = columns("equipment");

        assertThat(columns).hasSize(11);
        assertColumn(columns, "id", "bigint", "NO");
        assertThat(columns.get("id").get("EXTRA")).isEqualTo("auto_increment");
        assertColumn(columns, "inventory_code", "varchar(30)", "NO");
        assertColumn(columns, "name", "varchar(120)", "NO");
        assertColumn(columns, "description", "varchar(500)", "YES");
        assertColumn(columns, "category_id", "bigint", "NO");
        assertColumn(columns, "total_units", "int", "NO");
        assertColumn(columns, "status", "enum('DISPONIBLE','MANTENIMIENTO')", "NO");
        assertThat(columns.get("status").get("COLUMN_DEFAULT")).isEqualTo("DISPONIBLE");
        assertColumn(columns, "version", "bigint", "NO");
        assertThat(columns.get("version").get("COLUMN_DEFAULT")).isEqualTo("0");
        assertAuditColumns(columns);
    }

    @Test
    void uniqueAndSearchIndexesExist() {
        List<Map<String, Object>> index = jdbc.queryForList(
                "SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('categories', 'equipment') "
                        + "ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX");

        assertThat(index).extracting(r -> r.get("TABLE_NAME") + "." + r.get("INDEX_NAME") + ":" + r.get("NON_UNIQUE")
                        + ":" + r.get("SEQ_IN_INDEX") + ":" + r.get("COLUMN_NAME"))
                .containsExactly(
                        "categories.PRIMARY:0:1:id",
                        "categories.uk_categories_name:0:1:name",
                        "equipment.idx_equipment_category_deleted_at_name:1:1:category_id",
                        "equipment.idx_equipment_category_deleted_at_name:1:2:deleted_at",
                        "equipment.idx_equipment_category_deleted_at_name:1:3:name",
                        "equipment.idx_equipment_deleted_at_name:1:1:deleted_at",
                        "equipment.idx_equipment_deleted_at_name:1:2:name",
                        "equipment.PRIMARY:0:1:id",
                        "equipment.uk_equipment_inventory_code:0:1:inventory_code");
    }

    @Test
    void categoryForeignKeyIsRestrictAndChecksExist() {
        Map<String, Object> fk = jdbc.queryForMap("SELECT REFERENCED_TABLE_NAME, UPDATE_RULE, DELETE_RULE "
                + "FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() "
                + "AND CONSTRAINT_NAME = 'fk_equipment_category'");
        assertThat(fk).containsEntry("REFERENCED_TABLE_NAME", "categories")
                .containsEntry("UPDATE_RULE", "RESTRICT").containsEntry("DELETE_RULE", "RESTRICT");

        assertThat(jdbc.queryForList("SELECT CONSTRAINT_NAME FROM information_schema.CHECK_CONSTRAINTS "
                        + "WHERE CONSTRAINT_SCHEMA = DATABASE() AND (CONSTRAINT_NAME LIKE 'chk!_equipment!_%' ESCAPE '!' "
                        + "OR CONSTRAINT_NAME LIKE 'chk!_categories!_%' ESCAPE '!') ORDER BY CONSTRAINT_NAME",
                String.class))
                .containsExactly("chk_categories_name_not_blank", "chk_equipment_inventory_code_not_blank",
                        "chk_equipment_name_not_blank", "chk_equipment_total_units", "chk_equipment_version");
    }

    // ---------------------------------------------------------------- semillas

    @Test
    void referenceCategoriesAreSeededWithAccentsAndOrderedByName() {
        assertThat(categories.findAllByDeletedAtIsNullOrderByNameAsc()).extracting(Category::getName)
                .containsExactlyElementsOf(REFERENCE_CATEGORIES);
        // El texto llega intacto (utf8mb4): se compara en Java, no con la colacion que ignora tildes.
        assertThat(jdbc.queryForList("SELECT name FROM categories ORDER BY id", String.class))
                .containsExactly("Cómputo", "Audiovisual", "Laboratorio");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM categories WHERE description IS NOT NULL "
                + "AND created_at IS NOT NULL AND deleted_at IS NULL", Integer.class)).isEqualTo(3);
    }

    @Test
    void demoCatalogSeedsNineEquipmentEightActiveAcrossTheThreeCategories() {
        List<Map<String, Object>> demo = jdbc.queryForList("SELECT e.inventory_code, e.total_units, e.status, "
                + "e.deleted_at, c.name AS category FROM equipment e JOIN categories c ON c.id = e.category_id "
                + "WHERE e.inventory_code LIKE 'DEMO-%' ORDER BY e.inventory_code");

        assertThat(demo).hasSize(9);
        // 8 activos y uno ya dado de baja (lo referencia el prestamo historico "Equipo dado de baja").
        assertThat(demo).filteredOn(r -> r.get("deleted_at") == null).hasSize(8);
        assertThat(demo).filteredOn(r -> r.get("deleted_at") != null).extracting(r -> r.get("inventory_code"))
                .containsExactly("DEMO-CMP-003");
        assertThat(demo).allSatisfy(r -> assertThat((Integer) r.get("total_units")).isBetween(1, 5));
        assertThat(demo).extracting(r -> r.get("category")).containsOnlyElementsOf(REFERENCE_CATEGORIES)
                .containsAll(REFERENCE_CATEGORIES);
        // Uno en MANTENIMIENTO ("No disponible") y uno con una sola unidad (readme 0.4).
        assertThat(demo).filteredOn(r -> "MANTENIMIENTO".equals(r.get("status")))
                .extracting(r -> r.get("inventory_code")).containsExactly("DEMO-AV-003");
        assertThat(demo).filteredOn(r -> Integer.valueOf(1).equals(r.get("total_units")))
                .extracting(r -> r.get("inventory_code")).containsExactly("DEMO-AV-002");
    }

    @Test
    void demoCatalogIsIdempotentAndRespectsEquipmentRetiredFromTheApplication() {
        tx.executeWithoutResult(status -> {
            jdbc.update("UPDATE equipment SET deleted_at = CURRENT_TIMESTAMP WHERE inventory_code = 'DEMO-AV-002'");

            new ResourceDatabasePopulator(new ClassPathResource("db/seed/R__demo_catalog.sql")).execute(dataSource);
            new ResourceDatabasePopulator(new ClassPathResource("db/seed/R__demo_catalog.sql")).execute(dataSource);

            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM equipment WHERE inventory_code LIKE 'DEMO-%'",
                    Integer.class)).isEqualTo(9);
            // No reactiva ni duplica un equipo de ejemplo dado de baja.
            assertThat(jdbc.queryForObject("SELECT deleted_at FROM equipment WHERE inventory_code = 'DEMO-AV-002'",
                    LocalDateTime.class)).isNotNull();
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT deleted_at FROM equipment WHERE inventory_code = 'DEMO-AV-002'",
                LocalDateTime.class)).isNull();
    }

    @Test
    void migrationsWithoutTheSeedLocationLeaveOnlyReferenceCategoriesAsInProd() {
        DriverManagerDataSource prod = isolatedDatabase("it_catalog_prod");
        Flyway.configure().dataSource(prod).locations("classpath:db/migration").load().migrate();
        JdbcTemplate prodJdbc = new JdbcTemplate(prod);

        assertThat(prodJdbc.queryForList("SELECT name FROM categories WHERE deleted_at IS NULL ORDER BY name",
                String.class)).containsExactlyElementsOf(REFERENCE_CATEGORIES);
        assertThat(prodJdbc.queryForObject("SELECT COUNT(*) FROM equipment", Integer.class)).isZero();
        assertThat(prodJdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE script LIKE 'R__%'",
                Integer.class)).isZero();
    }

    @Test
    void aDatabaseSeededWithDemoCanStartLaterWithProdOnly() {
        DriverManagerDataSource evaluation = isolatedDatabase("it_catalog_demo_then_prod");
        Flyway.configure().dataSource(evaluation).locations("classpath:db/migration", "classpath:db/seed")
                .load().migrate();
        String[] patterns = flywayProperties.getIgnoreMigrationPatterns().toArray(String[]::new);

        // Sin db/seed el R__ queda "applied but not resolved": la configuracion lo ignora y la validacion pasa.
        Flyway prodOnly = Flyway.configure().dataSource(evaluation).locations("classpath:db/migration")
                .ignoreMigrationPatterns(patterns).load();
        prodOnly.validate();
        prodOnly.migrate();
        assertThat(new JdbcTemplate(evaluation).queryForObject("SELECT COUNT(*) FROM equipment", Integer.class))
                .isEqualTo(9);
    }

    // ---------------------------------------------------------------- restricciones

    @Test
    void inventoryCodeIsUniqueIgnoringCaseAndAccentsIncludingRetiredEquipment() {
        String code = uniqueCode();
        Long categoryId = categoryId("Cómputo");
        insertRaw(code, "Portátil", categoryId, 5);

        assertThatThrownBy(() -> insertRaw(code.toLowerCase(Locale.ROOT), "Otro", categoryId, 1))
                .isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uk_equipment_inventory_code");

        // RN-02a.2: el codigo de un equipo dado de baja sigue tomado.
        jdbc.update("UPDATE equipment SET deleted_at = CURRENT_TIMESTAMP WHERE inventory_code = ?", code);
        assertThatThrownBy(() -> insertRaw(code, "Reutilizado", categoryId, 1))
                .isInstanceOf(DuplicateKeyException.class);
        assertThat(equipment.existsByInventoryCode(code.toLowerCase(Locale.ROOT))).isTrue();
    }

    @Test
    void categoryNameIsUniqueIgnoringCaseAndAccentsAndNotBlank() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO categories (name) VALUES ('COMPUTO')"))
                .isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uk_categories_name");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO categories (name) VALUES ('   ')"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_categories_name_not_blank");
    }

    @Test
    void rowLevelRulesAreEnforcedByChecksAndTheForeignKey() {
        Long categoryId = categoryId("Laboratorio");

        assertThatThrownBy(() -> insertRaw(uniqueCode(), "Negativo", categoryId, -1))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_equipment_total_units");
        assertThatThrownBy(() -> insertRaw("   ", "Sin codigo", categoryId, 1))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_equipment_inventory_code_not_blank");
        assertThatThrownBy(() -> insertRaw(uniqueCode(), " ", categoryId, 1))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_equipment_name_not_blank");
        assertThatThrownBy(() -> insertRaw(uniqueCode(), "Huerfano", Long.MAX_VALUE, 1))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("fk_equipment_category");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO equipment (inventory_code, name, category_id, total_units, "
                + "status) VALUES (?, 'Estado', ?, 1, 'RETIRADO')", uniqueCode(), categoryId))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("status");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO equipment (inventory_code, name, category_id, total_units, "
                + "version) VALUES (?, 'Version', ?, 1, -1)", uniqueCode(), categoryId))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_equipment_version");

        // Cero unidades es valido en la base: solo lo produce una devolucion DANADO o PERDIDO (RN-05d.3).
        String zero = uniqueCode();
        insertRaw(zero, "Agotado por perdida", categoryId, 0);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT total_units, status, version FROM equipment WHERE inventory_code = ?", zero);
        assertThat(row).containsEntry("total_units", 0).containsEntry("status", "DISPONIBLE").containsEntry("version", 0L);
    }

    // ---------------------------------------------------------------- mapeo y repositorios

    @Test
    void persistsEquipmentWithAuditFromTheApplicationClockAndLoadsItsCategoryInOneQuery() {
        Category computo = category("Cómputo");
        String code = uniqueCode();
        LocalDateTime before = LocalDateTime.now(clock).withNano(0).minusSeconds(1);

        Equipment saved = equipment.saveAndFlush(Equipment.create(code, "Portátil Lenovo", "Con cargador", computo, 5,
                EquipmentStatus.DISPONIBLE));

        Map<String, Object> row = jdbc.queryForMap("SELECT inventory_code, name, description, category_id, total_units, "
                + "status, version, created_at, updated_at, deleted_at FROM equipment WHERE id = ?", saved.getId());
        assertThat(row).containsEntry("inventory_code", code).containsEntry("name", "Portátil Lenovo")
                .containsEntry("description", "Con cargador").containsEntry("category_id", computo.getId())
                .containsEntry("total_units", 5).containsEntry("status", "DISPONIBLE").containsEntry("version", 0L);
        assertThat((LocalDateTime) row.get("created_at")).isAfterOrEqualTo(before);
        assertThat(row.get("updated_at")).isNotNull();
        assertThat(row.get("deleted_at")).isNull();

        Equipment loaded = equipment.findWithCategoryByIdAndDeletedAtIsNull(saved.getId()).orElseThrow();
        // @EntityGraph: la categoria llega inicializada, sin una segunda consulta fuera de la transaccion.
        assertThat(Hibernate.isInitialized(loaded.getCategory())).isTrue();
        assertThat(loaded.getCategory().getName()).isEqualTo("Cómputo");
        assertThat(loaded.getCategoryId()).isEqualTo(computo.getId());

        // Sin grafo, el id de la categoria se lee de la columna sin inicializar el proxy.
        Equipment plain = equipment.findById(saved.getId()).orElseThrow();
        assertThat(plain.getCategoryId()).isEqualTo(computo.getId());
        assertThat(Hibernate.isInitialized(plain.getCategory())).isFalse();
    }

    @Test
    void duplicateCodeFromTheEntityIsRejectedByTheDatabase() {
        String code = uniqueCode();
        equipment.saveAndFlush(Equipment.create(code, "Uno", null, category("Cómputo"), 1, EquipmentStatus.DISPONIBLE));

        assertThat(equipment.existsByInventoryCode(code)).isTrue();
        assertThatThrownBy(() -> equipment.saveAndFlush(Equipment.create(code, "Dos", null, category("Cómputo"), 1,
                EquipmentStatus.DISPONIBLE)))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("uk_equipment_inventory_code");
    }

    @Test
    void existsByInventoryCodeAndIdNotIgnoresTheEditedEquipment() {
        Category audiovisual = category("Audiovisual");
        Equipment first = equipment.saveAndFlush(Equipment.create(uniqueCode(), "Uno", null, audiovisual, 1,
                EquipmentStatus.DISPONIBLE));
        Equipment second = equipment.saveAndFlush(Equipment.create(uniqueCode(), "Dos", null, audiovisual, 1,
                EquipmentStatus.DISPONIBLE));

        assertThat(equipment.existsByInventoryCodeAndIdNot(first.getInventoryCode(), first.getId())).isFalse();
        assertThat(equipment.existsByInventoryCodeAndIdNot(first.getInventoryCode(), second.getId())).isTrue();
    }

    @Test
    void concurrentEditsAreDetectedByTheVersion() {
        Category laboratorio = category("Laboratorio");
        Long id = equipment.saveAndFlush(Equipment.create(uniqueCode(), "Osciloscopio", null, laboratorio, 5,
                EquipmentStatus.DISPONIBLE)).getId();
        Equipment first = equipment.findById(id).orElseThrow();
        Equipment second = equipment.findById(id).orElseThrow();

        first.update(first.getInventoryCode(), "Osciloscopio", null, laboratorio, 4, EquipmentStatus.DISPONIBLE);
        equipment.saveAndFlush(first);
        second.update(second.getInventoryCode(), "Osciloscopio", null, laboratorio, 3, EquipmentStatus.MANTENIMIENTO);

        assertThatThrownBy(() -> equipment.saveAndFlush(second))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(jdbc.queryForMap("SELECT total_units, version FROM equipment WHERE id = ?", id))
                .containsEntry("total_units", 4).containsEntry("version", 1L);
    }

    @Test
    void lockForUpdateReturnsOnlyActiveEquipment() {
        Equipment saved = equipment.saveAndFlush(Equipment.create(uniqueCode(), "Multímetro", null,
                category("Laboratorio"), 2, EquipmentStatus.DISPONIBLE));

        Optional<Long> locked = tx.execute(s -> equipment.findActiveByIdForUpdate(saved.getId()).map(Equipment::getId));
        assertThat(locked).contains(saved.getId());

        tx.executeWithoutResult(s -> equipment.findById(saved.getId()).orElseThrow().softDelete(clock));
        Optional<Equipment> retired = tx.execute(s -> equipment.findActiveByIdForUpdate(saved.getId()));
        assertThat(retired).isEmpty();
    }

    // ---------------------------------------------------------------- borrado logico

    @Test
    void softDeletedEquipmentKeepsTheRowTheCodeAndTheHistoryReference() {
        String code = uniqueCode();
        Long id = equipment.saveAndFlush(Equipment.create(code, "Proyector", null, category("Audiovisual"), 1,
                EquipmentStatus.DISPONIBLE)).getId();

        tx.executeWithoutResult(s -> equipment.findById(id).orElseThrow().softDelete(clock));

        assertThat(equipment.findWithCategoryByIdAndDeletedAtIsNull(id)).isEmpty();
        // Sin @SQLRestriction (ADR R-7): sigue visible por id para el historial de sus prestamos.
        assertThat(equipment.findById(id)).get().extracting(Equipment::isActive).isEqualTo(false);
        assertThat(equipment.existsByInventoryCode(code)).isTrue();
        assertThat(jdbc.queryForMap("SELECT deleted_at, version FROM equipment WHERE id = ?", id))
                .containsEntry("version", 1L).extractingByKey("deleted_at").isNotNull();
    }

    @Test
    void removingEquipmentBecomesALogicalDeleteThatRespectsTheVersion() {
        Long id = equipment.saveAndFlush(Equipment.create(uniqueCode(), "Trípode", null, category("Audiovisual"), 2,
                EquipmentStatus.DISPONIBLE)).getId();

        // Red de seguridad de @SQLDelete: aun si alguien elimina la entidad, la fila se conserva.
        tx.executeWithoutResult(s -> em.remove(em.find(Equipment.class, id)));

        Map<String, Object> row = jdbc.queryForMap("SELECT deleted_at, version FROM equipment WHERE id = ?", id);
        assertThat(row.get("deleted_at")).isNotNull();
        assertThat(row).containsEntry("version", 1L);
        assertThat(equipment.findWithCategoryByIdAndDeletedAtIsNull(id)).isEmpty();
    }

    @Test
    void retiredCategoryDisappearsFromTheListButItsEquipmentStillLoadsIt() {
        tx.executeWithoutResult(status -> {
            Category laboratorio = category("Laboratorio");
            Long equipmentId = equipment.saveAndFlush(Equipment.create(uniqueCode(), "Microscopio", null, laboratorio,
                    1, EquipmentStatus.DISPONIBLE)).getId();
            em.clear();

            em.remove(em.find(Category.class, laboratorio.getId()));
            em.flush();
            em.clear();

            assertThat(jdbc.queryForObject("SELECT deleted_at FROM categories WHERE id = ?", LocalDateTime.class,
                    laboratorio.getId())).isNotNull();
            assertThat(categories.findByIdAndDeletedAtIsNull(laboratorio.getId())).isEmpty();
            assertThat(categories.findAllByDeletedAtIsNullOrderByNameAsc()).extracting(Category::getName)
                    .containsExactly("Audiovisual", "Cómputo");
            // Sin @SQLRestriction en Category: el equipo sigue cargando su categoria dada de baja.
            Equipment loaded = equipment.findById(equipmentId).orElseThrow();
            assertThat(loaded.getCategory().getName()).isEqualTo("Laboratorio");
            assertThat(loaded.getCategory().isActive()).isFalse();
            status.setRollbackOnly();
        });
        assertThat(categories.findAllByDeletedAtIsNullOrderByNameAsc()).extracting(Category::getName)
                .containsExactlyElementsOf(REFERENCE_CATEGORIES);
    }

    // ---------------------------------------------------------------- busqueda (HU-03, HU-02a)

    @Test
    void searchActiveFiltersByPartialNameCategoryAndStatusAndExcludesRetired() {
        String token = "zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        Category audiovisual = category("Audiovisual");
        Category computo = category("Cómputo");
        Equipment canon = save(token + " Cámara Canon EOS R10", audiovisual, EquipmentStatus.DISPONIBLE);
        Equipment sony = save(token + " cámara Sony", audiovisual, EquipmentStatus.MANTENIMIENTO);
        Equipment retired = save(token + " Cámara retirada", audiovisual, EquipmentStatus.DISPONIBLE);
        Equipment laptop = save(token + " Portátil", computo, EquipmentStatus.DISPONIBLE);
        Equipment literal = save(token + " Lente 100%", audiovisual, EquipmentStatus.DISPONIBLE);
        save(token + " Lente 1000", audiovisual, EquipmentStatus.DISPONIBLE);
        tx.executeWithoutResult(s -> equipment.findById(retired.getId()).orElseThrow().softDelete(clock));
        PageRequest page = PageRequest.of(0, 12, Sort.by("name").and(Sort.by("id")));

        // RN-03.1: parcial y sin distinguir mayusculas ni tildes; RN-03.4: la baja no aparece, MANTENIMIENTO si.
        Page<Equipment> cameras = equipment.searchActive(
                EquipmentRepository.containsPattern(token.toUpperCase(Locale.ROOT) + " CAMARA"), null, null, page);
        assertThat(cameras.getContent()).extracting(Equipment::getId).containsExactly(canon.getId(), sony.getId());
        assertThat(cameras.getTotalElements()).isEqualTo(2);
        // @EntityGraph: categoria inicializada en todas las filas (sin N+1 al mapear categoryName).
        assertThat(cameras.getContent()).allSatisfy(e -> assertThat(Hibernate.isInitialized(e.getCategory())).isTrue());
        assertThat(cameras.getContent()).extracting(e -> e.getCategory().getName())
                .containsOnly("Audiovisual");

        // Categoria exacta.
        assertThat(equipment.searchActive(EquipmentRepository.containsPattern(token), computo.getId(), null, page)
                .getContent()).extracting(Equipment::getId).containsExactly(laptop.getId());

        // Estado (solo el inventario lo usa).
        assertThat(equipment.searchActive(EquipmentRepository.containsPattern(token), null,
                EquipmentStatus.MANTENIMIENTO, page).getContent()).extracting(Equipment::getId)
                .containsExactly(sony.getId());

        // Los comodines del usuario se buscan literalmente: "100%" no encuentra "1000".
        assertThat(equipment.searchActive(EquipmentRepository.containsPattern(token + " Lente 100%"), null, null, page)
                .getContent()).extracting(Equipment::getId).containsExactly(literal.getId());

        // Paginacion: total y paginas con todos los activos del token (5 de 6).
        Page<Equipment> firstTwo = equipment.searchActive(EquipmentRepository.containsPattern(token), null, null,
                PageRequest.of(0, 2, Sort.by("name").and(Sort.by("id"))));
        assertThat(firstTwo.getTotalElements()).isEqualTo(5);
        assertThat(firstTwo.getTotalPages()).isEqualTo(3);
    }

    @Test
    void searchPlansUseTheCatalogIndexesWithoutSortingInMemory() {
        // Base aislada con volumen (3 000 equipos, 10 % dados de baja) para que el optimizador elija como en produccion.
        DriverManagerDataSource isolated = isolatedDatabase("it_catalog_plans");
        Flyway.configure().dataSource(isolated).locations("classpath:db/migration").load().migrate();
        JdbcTemplate plans = new JdbcTemplate(isolated);
        plans.update("""
                INSERT INTO equipment (inventory_code, name, category_id, total_units, deleted_at)
                WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 1000)
                SELECT CONCAT('X-', c.id, '-', s.n), CONCAT('Equipo ', LPAD(s.n, 4, '0')), c.id, 1 + (s.n % 5),
                       IF(s.n % 10 = 0, CURRENT_TIMESTAMP, NULL)
                FROM seq s CROSS JOIN categories c
                """);
        plans.execute("ANALYZE TABLE equipment, categories");
        Long categoryId = plans.queryForObject("SELECT MIN(id) FROM categories", Long.class);
        String select = "SELECT e.id, e.name, c.name FROM equipment e LEFT JOIN categories c ON c.id = e.category_id ";

        // Forma de la consulta de searchActive: los filtros nulos (? IS NULL OR ...) se simplifican en el optimizador.
        assertPlan(plans, select + "WHERE e.deleted_at IS NULL AND (NULL IS NULL OR e.category_id = NULL) "
                        + "AND (NULL IS NULL OR e.status = NULL) "
                        + "AND ('%quipo 01%' IS NULL OR e.name LIKE '%quipo 01%' ESCAPE '!') ORDER BY e.name, e.id LIMIT 12",
                "idx_equipment_deleted_at_name");
        assertPlan(plans, select + "WHERE e.deleted_at IS NULL AND (" + categoryId + " IS NULL OR e.category_id = "
                        + categoryId + ") AND (NULL IS NULL OR e.status = NULL) AND (NULL IS NULL OR e.name LIKE NULL) "
                        + "ORDER BY e.name, e.id LIMIT 12 OFFSET 24",
                "idx_equipment_category_deleted_at_name");
        // El COUNT de la paginacion se resuelve solo con el indice.
        Map<String, Object> count = plans.queryForMap("EXPLAIN SELECT COUNT(e.id) FROM equipment e "
                + "WHERE e.deleted_at IS NULL AND e.name LIKE '%quipo 01%' ESCAPE '!'");
        assertThat(count).containsEntry("key", "idx_equipment_deleted_at_name");
        assertThat((String) count.get("Extra")).contains("Using index");
    }

    // ---------------------------------------------------------------- utilidades

    private Equipment save(String name, Category category, EquipmentStatus status) {
        return equipment.saveAndFlush(Equipment.create(uniqueCode(), name, null, category, 1, status));
    }

    private Category category(String name) {
        return categories.findAllByDeletedAtIsNullOrderByNameAsc().stream()
                .filter(c -> c.getName().equals(name)).findFirst().orElseThrow();
    }

    private Long categoryId(String name) {
        return category(name).getId();
    }

    private static String uniqueCode() {
        return "IT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
    }

    private void insertRaw(String code, String name, Long categoryId, int totalUnits) {
        jdbc.update("INSERT INTO equipment (inventory_code, name, category_id, total_units) VALUES (?, ?, ?, ?)",
                code, name, categoryId, totalUnits);
    }

    private Map<String, Map<String, Object>> columns(String table) {
        Map<String, Map<String, Object>> columns = new HashMap<>();
        jdbc.queryForList("SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?", table)
                .forEach(row -> columns.put((String) row.get("COLUMN_NAME"), row));
        return columns;
    }

    private static void assertAuditColumns(Map<String, Map<String, Object>> columns) {
        assertColumn(columns, "created_at", "datetime", "NO");
        assertThat(columns.get("created_at").get("COLUMN_DEFAULT")).isEqualTo("CURRENT_TIMESTAMP");
        assertColumn(columns, "updated_at", "datetime", "YES");
        assertThat((String) columns.get("updated_at").get("EXTRA")).containsIgnoringCase("on update CURRENT_TIMESTAMP");
        assertColumn(columns, "deleted_at", "datetime", "YES");
    }

    private static void assertColumn(Map<String, Map<String, Object>> columns, String name, String type,
            String nullable) {
        assertThat(columns).containsKey(name);
        assertThat(columns.get(name).get("COLUMN_TYPE")).as(name + " type").isEqualTo(type);
        assertThat(columns.get(name).get("IS_NULLABLE")).as(name + " nullable").isEqualTo(nullable);
    }

    private static void assertPlan(JdbcTemplate jdbc, String query, String expectedIndex) {
        Map<String, Object> equipmentStep = jdbc.queryForList("EXPLAIN " + query).stream()
                .filter(r -> "e".equals(r.get("table"))).findFirst().orElseThrow();
        assertThat(equipmentStep).as(query).containsEntry("key", expectedIndex).containsEntry("type", "ref");
        assertThat(String.valueOf(equipmentStep.get("Extra"))).as(query).doesNotContain("filesort");
    }
}
