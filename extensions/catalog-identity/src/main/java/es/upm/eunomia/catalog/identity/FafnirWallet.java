package es.upm.eunomia.catalog.identity;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.common.Urls;
import es.upm.eunomia.catalog.spi.CredentialWallet;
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
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * The catalog's Fafnir wallet, used the way ds-protocol's {@code FafnirService} does: the key and a did:jwk over
 * it are registered once ({@code /keys/new}, {@code /dids/new}; the first DID becomes the default), OID4VCI offers
 * are resolved before acceptance and OID4VP requests are resolved before presentation (Fafnir 0.6).
 */
public class FafnirWallet implements CredentialWallet {

    private static final MediaType JSON = MediaType.get("application/json");

    private final EdcHttpClient http;
    private final String url;

    public FafnirWallet(EdcHttpClient http, String url) {
        this.http = http;
        this.url = Urls.trimSlash(url);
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

    /** The DID the wallet acts under; fails when it has none yet. */
    public Result<String> defaultDid() {
        var request = new Request.Builder().url(url + "/dids/default").get().build();
        return execute(request).map(json -> json.getString("did"));
    }

    /** Whether the wallet holds a credential of this type ({@code vc_type}, e.g. DataSpaceParticipant) still valid. */
    public Result<Boolean> holdsCredential(String vcType, Instant now) {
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
                            return until == null || Instant.parse(until).isAfter(now);
                        }));
            }
        } catch (IOException | JsonException | ClassCastException | DateTimeParseException e) {
            return Result.failure("Listing the wallet credentials: " + e.getMessage());
        }
    }

    /** Redeems a credential offer: the wallet fetches and stores the credential. */
    public Result<Void> receiveCredential(String credentialUri) {
        return resolve("/vci/resolve_offer", credentialUri)
                .compose(offer -> post("/vci/accept_offer", offer)).mapEmpty();
    }

    /** Resolves the request first, as Fafnir 0.6 only presents to requests it has seen. */
    @Override
    public Result<Void> present(String oid4vpUri) {
        return resolve("/vp/resolve_request", oid4vpUri)
                .compose(request -> post("/vp/present", Json.createObjectBuilder().add("uri", oid4vpUri).build()))
                .mapEmpty();
    }

    private Result<JsonObject> resolve(String path, String uri) {
        return post(path, Json.createObjectBuilder().add("uri", uri).build())
                .compose(value -> value.isEmpty() ? Result.failure("Empty wallet response for " + path) : Result.success(value));
    }

    private Result<JsonObject> post(String path, JsonObject body) {
        var request = new Request.Builder().url(url + path).post(RequestBody.create(body.toString(), JSON)).build();
        return execute(request);
    }

    private Result<JsonObject> execute(Request request) {
        try (var response = http.execute(request)) {
            var text = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) {
                return Result.failure("%s %s answered %d".formatted(request.method(), request.url(), response.code()));
            }
            // some calls answer nothing, or a bare string: neither is an error
            return Result.success(JsonText.object(text).orElse(JsonObject.EMPTY_JSON_OBJECT));
        } catch (IOException e) {
            return Result.failure("%s %s failed: %s".formatted(request.method(), request.url(), e.getMessage()));
        }
    }
}
