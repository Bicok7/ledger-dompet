package id.portofolio.ledger.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param baseUrl alamat publik aplikasi. Kosong berarti dihitung dari port yang dipakai server
 *                (berguna untuk test yang memakai port acak).
 */
@ConfigurationProperties("app")
public record AppProperties(String baseUrl, Gateway gateway, Limits limits, Demo demo) {

    /**
     * @param serverKey rahasia bersama untuk tanda tangan webhook dan Basic auth ke API gateway
     * @param url       alamat API gateway. Kosong berarti simulator di aplikasi ini sendiri.
     */
    public record Gateway(String serverKey, String url) {}

    public record Limits(long topupMin, long topupMax, long transferMin, long transferMax, long walletMax) {}

    public record Demo(boolean enabled) {}
}
