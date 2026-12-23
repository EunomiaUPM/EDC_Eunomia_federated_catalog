package es.upm.eunomia.catalog.gate.oid4vp;

import jakarta.json.Json;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import org.eclipse.edc.spi.result.Result;

import java.io.StringReader;
import java.util.List;

/**
 * Where the status of a credential is published: bit {@code index} of the list at {@code listUrl}, for the
 * {@code purpose} {@code revocation} or {@code suspension}. A grant keeps the entries of its credentials as JSON, to
 * check them again.
 */
public record StatusEntry(String issuer, String purpose, String listUrl, long index) {

    static final String REVOCATION = "revocation";
    static final String SUSPENSION = "suspension";

    /** The entries as a grant stores them. */
    public static String toJson(List<StatusEntry> entries) {
        var array = Json.createArrayBuilder();
        entries.forEach(entry -> array.add(Json.createObjectBuilder()
                .add("issuer", entry.issuer())
                .add("purpose", entry.purpose())
                .add("list", entry.listUrl())
                .add("index", entry.index())));
        return array.build().toString();
    }

    /** The entries a grant stored; none for null. */
    public static Result<List<StatusEntry>> fromJson(String json) {
        if (json == null) {
            return Result.success(List.of());
        }
        try (var reader = Json.createReader(new StringReader(json))) {
            return Result.success(reader.readArray().getValuesAs(JsonObject.class).stream()
                    .map(item -> new StatusEntry(item.getString("issuer"), item.getString("purpose"), item.getString("list"),
                            item.getJsonNumber("index").longValue()))
                    .toList());
        } catch (JsonException | ClassCastException | NullPointerException e) {
            return Result.failure("unreadable status entries");
        }
    }
}
