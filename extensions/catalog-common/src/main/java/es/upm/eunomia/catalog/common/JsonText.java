package es.upm.eunomia.catalog.common;

import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/** Reading and writing JSON that comes from outside, where anything may be missing or of another type. */
public final class JsonText {

    private JsonText() {
    }

    /** The JSON object in {@code text}; empty when it is anything else. */
    public static Optional<JsonObject> object(String text) {
        if (text == null || text.isEmpty()) {
            return Optional.empty();
        }
        try (var reader = Json.createReader(new StringReader(text))) {
            return reader.readValue() instanceof JsonObject object ? Optional.of(object) : Optional.empty();
        } catch (JsonException | IllegalStateException e) {
            return Optional.empty();
        }
    }

    /** The JSON object in a UTF-8 {@code body}; empty when it is anything else. */
    public static Optional<JsonObject> object(byte[] body) {
        return body == null ? Optional.empty() : object(new String(body, StandardCharsets.UTF_8));
    }

    /** The member {@code name} of {@code json} if it is an object; empty otherwise, also for a null {@code json}. */
    public static Optional<JsonObject> object(JsonObject json, String name) {
        return json != null && json.get(name) instanceof JsonObject object ? Optional.of(object) : Optional.empty();
    }

    /** The strings in {@code value}: itself if it is one, those of an array, none otherwise. */
    public static List<String> strings(JsonValue value) {
        if (value instanceof JsonString string) {
            return List.of(string.getString());
        }
        if (value instanceof JsonArray array) {
            return array.stream().filter(JsonString.class::isInstance).map(v -> ((JsonString) v).getString()).toList();
        }
        return List.of();
    }

    /** Adds {@code value} as text, instants in ISO 8601, unless it is null. */
    public static void addIfPresent(JsonObjectBuilder builder, String name, Object value) {
        if (value != null) {
            builder.add(name, value.toString());
        }
    }
}
