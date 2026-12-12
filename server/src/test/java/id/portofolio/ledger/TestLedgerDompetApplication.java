package id.portofolio.ledger;

import org.springframework.boot.SpringApplication;

/** Menjalankan aplikasi dengan Postgres dari Testcontainers, tanpa perlu docker compose. */
public class TestLedgerDompetApplication {

    public static void main(String[] args) {
        SpringApplication.from(LedgerDompetApplication::main).with(TestcontainersConfiguration.class).run(args);
    }
}
