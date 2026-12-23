package es.upm.eunomia.catalog.gate.oid4vp;

import es.upm.eunomia.catalog.common.JsonText;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;

import java.util.List;

/** The shapes the verifiable credentials data model leaves open. */
final class VcJson {

    private VcJson() {
    }

    /** {@code value} as an identifier: a string, or the {@code id} of an object; null otherwise. */
    static String idOf(JsonValue value) {
        if (value instanceof JsonString text) {
            return text.getString();
        }
        return value instanceof JsonObject object && object.get("id") instanceof JsonString id ? id.getString() : null;
    }

    /** One value or many: the elements of an array, the value itself, or nothing when it is absent. */
    static List<JsonValue> items(JsonValue value) {
        if (value instanceof JsonArray array) {
            return array.getValuesAs(JsonValue.class);
        }
        return value == null ? List.of() : List.of(value);
    }

    /** The document a JWT carries: under {@code claim} ({@code vc} or {@code vp}), or its own payload. */
    static JsonObject document(JsonObject payload, String claim) {
        return JsonText.object(payload, claim).orElse(payload);
    }
}
