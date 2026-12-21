package es.upm.eunomia.catalog.gnap;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import okhttp3.Request;
import org.eclipse.edc.http.spi.EdcHttpClient;

import java.io.StringReader;
import java.util.function.Function;

/**
 * Finds a peer's GNAP access endpoint like ds-protocol's {@code discover_gate}: the {@code AuthorizationServer}
 * service of the DID document at {@code /.well-known/did.json}, else {@code /api/v1/gate}; {@code /access} appended.
 */
public class GateDiscovery implements Function<String, String> {

    private final EdcHttpClient http;

    public GateDiscovery(EdcHttpClient http) {
        this.http = http;
    }

    @Override
    public String apply(String baseUrl) {
        var base = GnapClient.trim(baseUrl);
        var request = new Request.Builder().url(base + "/.well-known/did.json").get().build();
        try (var response = http.execute(request)) {
            if (response.isSuccessful() && response.body() != null) {
                try (var reader = Json.createReader(new StringReader(response.body().string()))) {
                    var services = reader.readObject().getJsonArray("service");
                    if (services != null) {
                        for (var service : services.getValuesAs(JsonObject.class)) {
                            if ("AuthorizationServer".equals(service.getString("type", null))
                                    && service.get("serviceEndpoint") instanceof JsonString endpoint) {
                                return GnapClient.trim(endpoint.getString()) + "/access";
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            // no DID document: the default gate
        }
        return GnapGrantService.defaultGate(base);
    }
}
