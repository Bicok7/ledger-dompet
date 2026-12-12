package id.portofolio.ledger;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Postgres untuk test. Biasanya lewat Testcontainers. Kalau {@code TEST_DATABASE_URL} diisi, test memakai
 * database itu (harus kosong di awal), untuk mesin yang tidak bisa menjalankan Docker.
 *
 * <p>Data antar test tidak dihapus (buku besar memang tidak bisa dihapus), jadi setiap test membuat pengguna sendiri.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    /** Satu container untuk semua kelas test dalam satu JVM; baru dibuat saat pertama kali dipakai. */
    private static final class Container {
        static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

        static {
            POSTGRES.start();
        }
    }

    @Bean
    @ServiceConnection
    @ConditionalOnExpression("#{environment['TEST_DATABASE_URL'] == null}")
    PostgreSQLContainer postgresContainer() {
        return Container.POSTGRES;
    }

    @Bean
    @ConditionalOnExpression("#{environment['TEST_DATABASE_URL'] != null}")
    DynamicPropertyRegistrar externalDatabase() {
        return registry -> {
            registry.add("spring.datasource.url", () -> System.getenv("TEST_DATABASE_URL"));
            registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USER", "ledger"));
            registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "ledger"));
        };
    }
}
