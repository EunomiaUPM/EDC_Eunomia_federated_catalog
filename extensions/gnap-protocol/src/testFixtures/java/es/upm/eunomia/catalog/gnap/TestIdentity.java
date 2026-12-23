package es.upm.eunomia.catalog.gnap;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import jakarta.json.Json;
import jakarta.json.JsonObject;

/** The key and certificate of a test agent, shared with the modules that test against the GNAP client. */
public final class TestIdentity {

    private TestIdentity() {
    }

    public static String resource(String name) {
        try (var in = TestIdentity.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalArgumentException("No test resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static JsonObject json(String name) {
        try (var reader = Json.createReader(new java.io.StringReader(resource(name)))) {
            return reader.readObject();
        }
    }

    public static GnapIdentity identity() {
        return GnapIdentity.fromPem(resource("test-identity/private_key.pem"), resource("test-identity/cert.pem"));
    }
}
