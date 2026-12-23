package es.upm.eunomia.catalog.gate.api;

import jakarta.json.JsonObject;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** Answers that no cache may keep, as they carry tokens or depend on one. */
final class Answers {

    private Answers() {
    }

    static Response json(int status, JsonObject body) {
        return Response.status(status).header("Cache-Control", "no-store")
                .type(MediaType.APPLICATION_JSON_TYPE).entity(body.toString()).build();
    }

    static Response ok(JsonObject body) {
        return json(200, body);
    }

    static Response empty(int status) {
        return Response.status(status).header("Cache-Control", "no-store").build();
    }
}
