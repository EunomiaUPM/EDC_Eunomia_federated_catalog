package es.upm.eunomia.catalog.registry;

import com.sun.net.httpserver.HttpServer;
import dev.failsafe.RetryPolicy;
import okhttp3.OkHttpClient;
import org.eclipse.edc.http.client.EdcHttpClientImpl;
import org.eclipse.edc.spi.monitor.Monitor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class DspEndpointResolverTest {

    private HttpServer server;
    private String base;
    private volatile int status = 200;
    private volatile String document;

    private final DspEndpointResolver resolver = new DspEndpointResolver(
            new EdcHttpClientImpl(new OkHttpClient(), RetryPolicy.<okhttp3.Response>builder().withMaxRetries(0).build(), mock(Monitor.class)),
            "2025-1");

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(DspEndpointResolver.WELL_KNOWN, exchange -> {
            var bytes = document == null ? new byte[0] : document.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void appendsARelativePathToTheBaseUrl() {
        // a ds-protocol agent
        document = """
                {"protocolVersions":[{"version":"2025-1","path":"/dsp/current/","binding":"HTTPS"}]}""";

        assertThat(resolver.resolve(base + "/").getContent()).isEqualTo(base + "/dsp/current");
    }

    @Test
    void picksTheWantedVersion() {
        // an EDC connector announcing two versions
        document = """
                {"protocolVersions":[{"version":"v0.8","path":"/api/dsp"},
                                     {"version":"2025-1","path":"/api/dsp/2025-1"}]}""";

        assertThat(resolver.resolve(base).getContent()).isEqualTo(base + "/api/dsp/2025-1");
    }

    @Test
    void keepsAnAbsolutePathOnTheSameOrigin() {
        document = """
                {"protocolVersions":[{"version":"2025-1","path":"%s/api/dsp/2025-1"}]}""".formatted(base);

        assertThat(resolver.resolve(base).getContent()).isEqualTo(base + "/api/dsp/2025-1");
    }

    @Test
    void refusesAnAbsolutePathToAnotherOrigin() {
        document = """
                {"protocolVersions":[{"version":"2025-1","path":"https://dsp.proveedor-a.org/api/dsp/2025-1"}]}""";

        var result = resolver.resolve(base);

        assertThat(result.failed()).isTrue();
        assertThat(result.getFailureDetail()).contains("not on the agent's origin");
    }

    @Test
    void refusesARedirectToAnotherOrigin() throws IOException {
        var other = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        other.createContext(DspEndpointResolver.WELL_KNOWN, exchange -> {
            var bytes = "{\"protocolVersions\":[{\"version\":\"2025-1\",\"path\":\"/dsp\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        other.start();
        try {
            server.removeContext(DspEndpointResolver.WELL_KNOWN);
            server.createContext(DspEndpointResolver.WELL_KNOWN, exchange -> {
                exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + other.getAddress().getPort() + DspEndpointResolver.WELL_KNOWN);
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            });

            var result = resolver.resolve(base);

            assertThat(result.failed()).isTrue();
            assertThat(result.getFailureDetail()).contains("redirected");
        } finally {
            other.stop(0);
        }
    }

    @Test
    void failsWithoutTheWantedVersion() {
        document = """
                {"protocolVersions":[{"version":"v0.8","path":"/api/dsp"}]}""";

        var result = resolver.resolve(base);

        assertThat(result.failed()).isTrue();
        assertThat(result.getFailureDetail()).contains("2025-1");
    }

    @Test
    void failsOnAnErrorOrAnUnreadableDocument() {
        status = 404;
        assertThat(resolver.resolve(base).failed()).isTrue();

        status = 200;
        document = "<html>";
        assertThat(resolver.resolve(base).failed()).isTrue();

        document = "{\"protocolVersions\":\"2025-1\"}";
        assertThat(resolver.resolve(base).failed()).isTrue();
    }

    @Test
    void failsWhenTheAgentIsDown() {
        server.stop(0);

        assertThat(resolver.resolve(base).failed()).isTrue();
    }
}
