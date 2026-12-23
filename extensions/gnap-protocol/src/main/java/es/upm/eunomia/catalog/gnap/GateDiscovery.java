package es.upm.eunomia.catalog.gnap;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.common.Urls;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import okhttp3.Request;
import org.eclipse.edc.http.spi.EdcHttpClient;

import java.io.IOException;
import java.util.Optional;

/**
 * Finds a peer's GNAP access endpoint like ds-protocol's {@code discover_gate}: the {@value #SERVICE} service of the DID
 * document at {@code /.well-known/did.json}, else {@code /api/v1/gate}; {@code /access} appended.
 */
public class GateDiscovery {

    static final String SERVICE = "AuthorizationServer";

    private final EdcHttpClient http;

    public GateDiscovery(EdcHttpClient http) {
        this.http = http;
    }

    /** Where a gate is when no DID document says otherwise. */
    public static String defaultGate(String baseUrl) {
        return Urls.trimSlash(baseUrl) + "/api/v1/gate/access";
    }

    /** The access endpoint of the peer at {@code baseUrl}; the default one if its document cannot be read. */
    public String find(String baseUrl) {
        return document(Urls.trimSlash(baseUrl) + "/.well-known/did.json")
                .flatMap(GateDiscovery::announcedGate)
                .orElseGet(() -> defaultGate(baseUrl));
    }

    private Optional<JsonObject> document(String url) {
        var request = new Request.Builder().url(url).get().build();
        try (var response = http.execute(request)) {
            return response.isSuccessful() && response.body() != null ? JsonText.object(response.body().string()) : Optional.empty();
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private static Optional<String> announcedGate(JsonObject document) {
        if (!(document.get("service") instanceof JsonArray services)) {
            return Optional.empty();
        }
        return services.stream()
                .filter(JsonObject.class::isInstance).map(JsonObject.class::cast)
                .filter(service -> service.get("type") instanceof JsonString type && SERVICE.equals(type.getString()))
                .filter(service -> service.get("serviceEndpoint") instanceof JsonString)
                .findFirst()
                .map(service -> Urls.trimSlash(service.getString("serviceEndpoint")) + "/access");
    }
}
