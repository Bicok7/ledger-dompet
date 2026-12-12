package id.portofolio.ledger.unit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Aturan batas antar bagian yang tidak bisa dijaga oleh compiler. Sederhana (membaca teks sumber),
 * tapi cukup untuk mencegah jalan pintas yang tidak sengaja.
 */
class ArchitectureTest {

    private static final Path SRC = Path.of("src/main/java/id/portofolio/ledger");

    @Test
    void hanyaPaketGatewayYangMenyentuhTabelGateway() throws IOException {
        try (Stream<Path> files = Files.walk(SRC)) {
            var offenders = files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.startsWith(SRC.resolve("gateway")))
                    .filter(p -> read(p).contains("gateway_sim."))
                    .toList();
            assertThat(offenders).as("Bagian dompet harus lewat HTTP (GatewayClient), bukan membaca tabel gateway").isEmpty();
        }
    }

    @Test
    void saldoHanyaDiubahOlehLedgerService() throws IOException {
        try (Stream<Path> files = Files.walk(SRC)) {
            var offenders = files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> read(p).contains("UPDATE accounts"))
                    .map(p -> SRC.relativize(p).toString().replace('\\', '/'))
                    .toList();
            assertThat(offenders).containsExactly("ledger/AccountRepository.java");
        }
    }

    private static String read(Path p) {
        try {
            return Files.readString(p);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
