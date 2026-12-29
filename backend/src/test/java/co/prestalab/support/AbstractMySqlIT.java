package co.prestalab.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;

/**
 * Base de las pruebas de integracion: un unico MySQL 8 por JVM compartido por todas las clases (patron de
 * contenedor singleton; Ryuk lo elimina al terminar). No se borra ningun dato entre pruebas.
 */
public abstract class AbstractMySqlIT {

    /** Secreto de /api/internal/** en las pruebas de integracion. */
    protected static final String CRON_SECRET = "it-cron-secret-0123456789abcdef";

    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        // Las pruebas crean a proposito prestamos con plazo vencido: el planificador no debe cerrarlos.
        registry.add("prestalab.jobs.scheduling-enabled", () -> "false");
        registry.add("prestalab.jobs.cron-secret", () -> CRON_SECRET);
    }

    /**
     * Crea una base vacia y aislada en el mismo contenedor (usuario root) y devuelve un {@code DataSource} hacia ella.
     * Sirve para aplicar las migraciones con otra configuracion (por ejemplo, el perfil {@code prod} sin
     * {@code db/seed}) o para cargar volumen sin ensuciar la base compartida por el contexto de Spring.
     */
    protected static DriverManagerDataSource isolatedDatabase(String prefix) {
        String database = prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection connection = DriverManager.getConnection(rootUrl(""), "root", MYSQL.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE `" + database + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        } catch (SQLException e) {
            throw new IllegalStateException("No se pudo crear la base aislada " + database, e);
        }
        return new DriverManagerDataSource(rootUrl(database), "root", MYSQL.getPassword());
    }

    private static String rootUrl(String database) {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MySQLContainer.MYSQL_PORT) + "/"
                + database + "?useSSL=false&allowPublicKeyRetrieval=true";
    }
}
