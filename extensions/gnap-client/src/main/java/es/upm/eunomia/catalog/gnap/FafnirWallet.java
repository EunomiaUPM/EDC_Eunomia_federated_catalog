package es.upm.eunomia.catalog.gnap;

import jakarta.json.Json;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.result.Result;

import java.io.IOException;
import java.io.StringReader;

/**
 * The catalog's Fafnir wallet, used the way ds-protocol's {@code FafnirService} does: the key and a did:jwk over
 * it are registered once ({@code /keys/new}, {@code /dids/new}; the first DID becomes the default), OID4VCI offers
 * are redeemed with {@code /oid4vci} and OID4VP requests answered with {@code /oid4vp}.
 */
public class FafnirWallet {

    private static final MediaType JSON = MediaType.get("application/json");

    private final EdcHttpClient http;
    private final String url;

    public FafnirWallet(EdcHttpClient http, String url) {
        this.http = http;
        this.url = GnapClient.trim(url);
    }

    /** The wallet's default DID, registering key and DID first when the wallet is empty. */
    public Result<String> ensureIdentity(String keyId, String privateKeyPem, String certificatePem) {
        var current = defaultDid();
        if (current.succeeded()) {
            return current;
        }
        var key = Json.createObjectBuilder().add("id", keyId).add("alias", "base").add("pem", privateKeyPem).build();
        var registered = post("/keys/new", key);
        if (registered.failed()) {
            return Result.failure("Registering the key in the wallet: " + registered.getFailureDetail());
        }
        var did = Json.createObjectBuilder()
                .add("alias", "base")
                .add("builder", Json.createObjectBuilder().add("Jwk", Json.createObjectBuilder().add("pem", privateKeyPem)))
                .add("keys", Json.createArrayBuilder().add(keyId))
                .add("cert", certificatePem)
                .build();
        var created = post("/dids/new", did);
        if (created.failed()) {
            return Result.failure("Registering the DID in the wallet: " + created.getFailureDetail());
        }
        return Result.success(created.getContent().getString("did"));
    }

    public Result<String> defaultDid() {
        var request = new Request.Builder().url(url + "/dids/default").get().build();
        return execute(request).map(json -> json.getString("did"));
    }

    /** Whether the wallet holds a credential of this type ({@code vc_type}, e.g. DataSpaceParticipant) still valid. */
    public Result<Boolean> holdsCredential(String vcType, java.time.Instant now) {
        var request = new Request.Builder().url(url + "/vcs/all").get().build();
        try (var response = http.execute(request)) {
            if (!response.isSuccessful()) {
                return Result.failure("GET %s answered %d".formatted(request.url(), response.code()));
            }
            try (var reader = Json.createReader(new StringReader(response.body().string()))) {
                return Result.success(reader.readArray().stream()
                        .map(JsonObject.class::cast)
                        .filter(vc -> vcType.equals(vc.getString("vc_type", null)))
                        .anyMatch(vc -> {
                            var until = vc.getString("valid_until", null);
                            return until == null || java.time.Instant.parse(until).isAfter(now);
                        }));
            }
        } catch (IOException | JsonException | ClassCastException | java.time.format.DateTimeParseException e) {
            return Result.failure("Listing the wallet credentials: " + e.getMessage());
        }
    }

    /** Redeems a credential offer: the wallet fetches and stores the credential. */
    public Result<Void> receiveCredential(String credentialUri) {
        return post("/oid4vci", Json.createObjectBuilder().add("uri", credentialUri).build()).mapEmpty();
    }

    /** Answers a presentation request: the wallet sends the presentation to the verifier. */
    public Result<Void> present(String oid4vpUri) {
        return post("/oid4vp", Json.createObjectBuilder().add("uri", oid4vpUri).build()).mapEmpty();
    }

    private Result<JsonObject> post(String path, JsonObject body) {
        var request = new Request.Builder().url(url + path).post(RequestBody.create(body.toString(), JSON)).build();
        return execute(request);
    }

    private Result<JsonObject> execute(Request request) {
        try (var response = http.execute(request)) {
            var text = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) {
                return Result.failure("%s %s answered %d: %s".formatted(request.method(), request.url(), response.code(), abbreviate(text)));
            }
            if (text.isBlank()) {
                return Result.success(JsonObject.EMPTY_JSON_OBJECT);
            }
            try (var reader = Json.createReader(new StringReader(text))) {
                var value = reader.readValue();
                return Result.success(value instanceof JsonObject object ? object : JsonObject.EMPTY_JSON_OBJECT);
            } catch (JsonException e) {
                return Result.success(JsonObject.EMPTY_JSON_OBJECT);
            }
        } catch (IOException e) {
            return Result.failure("%s %s failed: %s".formatted(request.method(), request.url(), e.getMessage()));
        }
    }

    private static String abbreviate(String text) {
        return text.length() > 300 ? text.substring(0, 300) + "…" : text;
    }
}
