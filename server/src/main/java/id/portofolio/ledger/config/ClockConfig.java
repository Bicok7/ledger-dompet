package id.portofolio.ledger.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    /** Tanggal bisnis (rekonsiliasi harian, "bulan ini") mengikuti WIB, bukan zona waktu server. */
    public static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");

    @Bean
    Clock clock() {
        return Clock.system(ZONE);
    }
}
