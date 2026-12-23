package es.upm.eunomia.catalog.gate;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.monitor.Monitor;

import java.io.IOException;

/**
 * Tells the agent how the interaction ended, at the finish URI it gave (RFC 9635, section 4.2.2). A push that does not
 * arrive is only logged: the grant stays unfinished and expires.
 */
class FinishPush {

    private static final MediaType JSON = MediaType.get("application/json");

    private final EdcHttpClient http;
    private final Monitor monitor;

    FinishPush(EdcHttpClient http, Monitor monitor) {
        this.http = http;
        this.monitor = monitor;
    }

    /** The presentation verified: the agent may continue. */
    void presented(GateGrant grant) {
        push(grant, Json.createObjectBuilder()
                .add("interact_ref", grant.interaction().interactRef())
                .add("hash", grant.interaction().hash())
                .build());
    }

    /** It did not: {@code reason} says why. */
    void rejected(GateGrant grant, String reason) {
        push(grant, Json.createObjectBuilder().add("rejected", reason).build());
    }

    private void push(GateGrant grant, JsonObject body) {
        var request = new Request.Builder().url(grant.interaction().finishUri())
                .header("Accept", "application/json")
                .post(RequestBody.create(body.toString(), JSON))
                .build();
        try (var response = http.execute(request)) {
            if (!response.isSuccessful()) {
                monitor.warning("the client of grant %s answered the finish with %d".formatted(grant.id(), response.code()));
            }
        } catch (IOException | RuntimeException e) {
            monitor.warning("finish of grant %s not delivered: %s".formatted(grant.id(), e.getMessage()));
        }
    }
}
