package es.upm.eunomia.catalog.gate;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import org.eclipse.edc.spi.EdcException;

/**
 * A request the gate refuses, with its HTTP status and GNAP error code (RFC 9635, section 3.6). The message is sent to
 * the agent, so it says what was wrong without echoing secrets. Thrown inside a transaction, it rolls it back.
 */
public class GateException extends EdcException {

    private final int status;
    private final String code;

    GateException(int status, String code, String description) {
        super(description);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    /** {@code {"error": {"code", "description"}}}. */
    public JsonObject body() {
        return Json.createObjectBuilder()
                .add("error", Json.createObjectBuilder().add("code", code).add("description", getMessage()))
                .build();
    }

    static GateException invalidRequest(String description) {
        return new GateException(400, "invalid_request", description);
    }

    static GateException invalidClient(String description) {
        return new GateException(400, "invalid_client", description);
    }

    /** The caller did not prove it holds the client's key. */
    static GateException notProven(String description) {
        return new GateException(401, "invalid_client", description);
    }

    static GateException invalidContinuation(String description) {
        return new GateException(400, "invalid_continuation", description);
    }

    static GateException invalidRotation(String description) {
        return new GateException(400, "invalid_rotation", description);
    }

    static GateException denied(int status, String description) {
        return new GateException(status, "request_denied", description);
    }

    static GateException unknown(String code, String description) {
        return new GateException(404, code, description);
    }

    /** Another call changed the grant first. */
    static GateException changed(String code) {
        return new GateException(409, code, "the grant changed meanwhile");
    }
}
