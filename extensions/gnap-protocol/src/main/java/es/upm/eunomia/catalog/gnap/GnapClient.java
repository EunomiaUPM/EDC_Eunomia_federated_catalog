package es.upm.eunomia.catalog.gnap;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.gnap.httpsig.HttpSigSigner;
import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.result.Result;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * GNAP client of the catalog, built like ds-protocol's ({@code VCReqService}, {@code GnapPeerConnectorService},
 * {@code BasicCallbackService}): every request carries the certificate as key ({@code proof: httpsig}) and an HTTP
 * message signature over the exact URL it goes to.
 */
public class GnapClient {

    public static final String CLASS_ID = "FederatedCatalog";
    private static final MediaType JSON = MediaType.get(HttpSigSigner.CONTENT_TYPE);
    private static final byte[] NO_BODY = new byte[0];

    private final EdcHttpClient http;
    private final HttpSigSigner signer;
    private final String displayName;

    /** {@code displayName} is how agents and the authority show the catalog; GNAP requires one. */
    public GnapClient(EdcHttpClient http, HttpSigSigner signer, String displayName) {
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("GNAP display.name is required");
        }
        this.http = http;
        this.signer = signer;
        this.displayName = displayName.strip();
    }

    /**
     * Asks an authority for a credential ({@code GrantRequest::new_vc}). Heimdall approves certificate-only
     * requests at once and answers with the OID4VCI offer the wallet then redeems.
     */
    public Result<GnapResponse> requestCredential(String gateUrl, String vcConfiguration, String callbackUri, String nonce) {
        var body = Json.createObjectBuilder()
                .add("credential_request", Json.createObjectBuilder()
                        .add("credential_configurations", Json.createArrayBuilder().add(vcConfiguration)))
                .add("client", client())
                .add("interact", interact("", callbackUri, nonce))
                .build();
        return post(gateUrl, bytes(body), null);
    }

    /**
     * Asks a peer for an access token ({@code GrantRequest::new_token}) with an OID4VP interaction finished by a
     * push to {@code callbackUri}.
     */
    public Result<GnapResponse> requestAccess(String gateUrl, JsonArray access, String callbackUri, String nonce) {
        var body = Json.createObjectBuilder()
                .add("access_token", Json.createObjectBuilder().add("access", access))
                .add("client", client())
                .add("interact", interact("oid4vp", callbackUri, nonce))
                .build();
        return post(gateUrl, bytes(body), null);
    }

    /** Continues a grant once the interaction finished. */
    public Result<GnapResponse> continueGrant(String continueUri, String continueToken, String interactRef) {
        var body = Json.createObjectBuilder().add("interact_ref", interactRef).build();
        return post(continueUri, bytes(body), continueToken);
    }

    /** Rotates the access token with its management token. */
    public Result<GnapResponse> rotate(String manageUri, String manageToken) {
        return post(manageUri, NO_BODY, manageToken);
    }

    /** Revokes the access token with its management token. */
    public Result<Void> revoke(String manageUri, String manageToken) {
        try (var response = http.execute(signed("DELETE", manageUri, NO_BODY, manageToken))) {
            return response.isSuccessful() ? Result.success()
                    : Result.failure("Revocation answered %d".formatted(response.code()));
        } catch (IOException e) {
            return Result.failure("Revocation failed: " + e.getMessage());
        }
    }

    /** Who asks. Display metadata is never an assertion of authority: credentials establish the participant type. */
    private JsonObject client() {
        return Json.createObjectBuilder()
                .add("key", Json.createObjectBuilder()
                        .add("proof", "httpsig")
                        .add("cert", signer.identity().certificateBase64()))
                .add("class_id", CLASS_ID)
                .add("display", Json.createObjectBuilder().add("name", displayName))
                .build();
    }

    private static JsonObject interact(String start, String callbackUri, String nonce) {
        return Json.createObjectBuilder()
                .add("start", Json.createArrayBuilder().add(start))
                .add("finish", Json.createObjectBuilder()
                        .add("method", "push")
                        .add("uri", callbackUri)
                        .add("nonce", nonce)
                        .add("hash_method", InteractionHash.DEFAULT_METHOD))
                .build();
    }

    private Result<GnapResponse> post(String url, byte[] body, String gnapToken) {
        try (var response = http.execute(signed("POST", url, body, gnapToken))) {
            var text = response.body() == null ? "" : response.body().string();
            var parsed = parse(text);
            if (parsed == null) {
                return Result.failure("POST %s answered %d without a GNAP response".formatted(url, response.code()));
            }
            if (parsed.kind() == GnapResponse.Kind.ERROR) {
                return Result.failure("POST %s answered %d: %s".formatted(url, response.code(), parsed.error()));
            }
            return response.isSuccessful() ? Result.success(parsed)
                    : Result.failure("POST %s answered %d".formatted(url, response.code()));
        } catch (IOException e) {
            return Result.failure("POST %s failed: %s".formatted(url, e.getMessage()));
        }
    }

    /** The grant response in {@code text}, null if there is none. */
    private static GnapResponse parse(String text) {
        try {
            return JsonText.object(text).map(GnapResponse::parse).orElse(null);
        } catch (IllegalArgumentException | ClassCastException | NullPointerException e) {
            return null; // members missing or of another type
        }
    }

    private Request signed(String method, String url, byte[] body, String gnapToken) {
        var authorization = gnapToken == null ? null : "GNAP " + gnapToken;
        var builder = new Request.Builder().url(url).method(method, RequestBody.create(body, JSON));
        signer.sign(method, url, body, authorization).forEach(builder::header);
        if (authorization != null) {
            builder.header("Authorization", authorization);
        }
        return builder.build();
    }

    private static byte[] bytes(JsonObject json) {
        return json.toString().getBytes(StandardCharsets.UTF_8);
    }
}
