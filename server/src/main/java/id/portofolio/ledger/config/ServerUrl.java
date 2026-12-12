package id.portofolio.ledger.config;

import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Alamat aplikasi untuk URL webhook dan redirect dari gateway. */
@Component
public class ServerUrl {

    private final String configured;
    private volatile int port = 8080;

    public ServerUrl(AppProperties props) {
        this.configured = props.baseUrl() == null ? "" : props.baseUrl().replaceAll("/+$", "");
    }

    @EventListener
    void onStarted(WebServerInitializedEvent event) {
        this.port = event.getWebServer().getPort();
    }

    public String get() {
        return configured.isBlank() ? "http://localhost:" + port : configured;
    }
}
