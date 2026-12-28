package co.prestalab.shared;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import testsupport.audit.AuditProbe;

/**
 * Perfil e2e: el reloj arranca hoy a las 09:00 de Bogota y la auditoria JPA usa ese mismo reloj
 * (no el de MySQL ni el del sistema). Esquema de prueba aislado: solo se escanea {@link AuditProbe} y usa su propio
 * contenedor MySQL, para que su tabla (create-drop) no contamine el esquema Flyway de las demas pruebas.
 */
@Testcontainers
// El contexto (create-drop) debe cerrarse mientras su contenedor propio sigue vivo; si queda en cache, el cierre
// en el hook de la JVM intenta borrar el esquema contra un MySQL ya detenido y bloquea 30 s (aviso de failsafe).
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.cache.type=none"})
@ActiveProfiles({"dev", "e2e"})
class E2eClockAuditingIT {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0");

    @TestConfiguration
    @EntityScan(basePackageClasses = AuditProbe.class)
    static class ProbeEntities {}

    @Autowired
    private Clock clock;

    @Autowired
    private TransactionTemplate tx;

    @PersistenceContext
    private EntityManager em;

    @Test
    void clockStartsAtNineInTheInstitutionZoneAndKeepsRunning() {
        ZonedDateTime now = ZonedDateTime.now(clock);

        assertThat(now.getZone().getId()).isEqualTo("America/Bogota");
        assertThat(now.getHour()).isEqualTo(9);
        assertThat(Duration.between(Instant.now(), clock.instant()).abs()).isNotEqualTo(Duration.ZERO);
    }

    @Test
    void auditColumnsAndSoftDeleteUseTheApplicationClock() {
        AuditProbe saved = tx.execute(status -> {
            AuditProbe probe = new AuditProbe();
            em.persist(probe);
            return probe;
        });

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getCreatedAt().getHour()).isEqualTo(9);
        assertThat(saved.getCreatedAt()).isBefore(LocalDateTime.now(clock).plusSeconds(1));
        assertThat(saved.getUpdatedAt()).isEqualTo(saved.getCreatedAt());

        tx.executeWithoutResult(status -> em.find(AuditProbe.class, saved.getId()).softDelete(clock));

        AuditProbe reloaded = tx.execute(status -> em.find(AuditProbe.class, saved.getId()));
        assertThat(reloaded.isDeleted()).isTrue();
        assertThat(reloaded.getDeletedAt().getHour()).isEqualTo(9);
        assertThat(reloaded.getUpdatedAt()).isAfterOrEqualTo(reloaded.getCreatedAt());
    }
}
