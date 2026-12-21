package es.upm.eunomia.catalog.gnap;

import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.result.Result;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

/**
 * GNAP client of the catalog, built like ds-protocol's ({@code VCReqService}, {@code GnapPeerConnectorService},
 * {@code BasicCallbackService}): every request carries the certificate as key ({@code proof: httpsig}) and an HTTP
 * message signature over the exact URL it goes to.
 */
public class GnapClient {

    public static final String DATASET = "https://w3id.org/gnap4ds/dataset";
    /** What the federated catalog is in the dataspace: Heimdall registers it as such ({@code ParticipantType::Catalog}). */
    public static final String PARTICIPANT_TYPE = "Catalog";
    private static final MediaType JSON = MediaType.get(HttpSigSigner.CONTENT_TYPE);

    private final EdcHttpClient http;
    private final HttpSigSigner signer;
    private final String classId;

    public GnapClient(EdcHttpClient http, HttpSigSigner signer, String classId) {
        this.http = http;
        this.signer = signer;
        this.classId = classId;
    }

    /**
     * Asks an authority for a credential ({@code GrantRequest::new_vc}). Heimdall approves certificate-only
     * requests at once and answers with the OID4VCI offer the wallet then redeems.
     */
    public Result<GnapResponse> requestCredential(String gateUrl, String vcType, String callbackUri, String nonce) {
        var body = Json.createObjectBuilder()
                .add("credential_request", Json.createObjectBuilder()
                        .add("credential_configurations", Json.createArrayBuilder().add(vcType)))
                .add("client", client())
                .add("interact", interact("", callbackUri, nonce))
                .build();
        return send("POST", gateUrl, body, null);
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
        return send("POST", gateUrl, body, null);
    }

    /** What a catalog request needs ({@code AccessNeed::Catalog::to_request}): the datasets under the DSP base. */
    public static JsonArray catalogAccess(String dspBase) {
        return Json.createArrayBuilder()
                .add(Json.createObjectBuilder()
                        .add("type", DATASET)
                        .add("locations", Json.createArrayBuilder().add(trim(dspBase) + "/catalog/datasets")))
                .build();
    }

    /** Continues a grant once the interaction finished. */
    public Result<GnapResponse> continueGrant(String continueUri, String continueToken, String interactRef) {
        var body = Json.createObjectBuilder().add("interact_ref", interactRef).build();
        return send("POST", continueUri, body, "GNAP " + continueToken);
    }

    /** Rotates the access token with its management token. */
    public Result<GnapResponse> rotate(String manageUri, String manageToken) {
        return send("POST", manageUri, null, "GNAP " + manageToken);
    }

    /** Revokes the access token with its management token. */
    public Result<Void> revoke(String manageUri, String manageToken) {
        var request = signed("DELETE", manageUri, new byte[0], "GNAP " + manageToken);
        try (var response = http.execute(request)) {
            return response.isSuccessful() ? Result.success()
                    : Result.failure("Revocation answered %d".formatted(response.code()));
        } catch (IOException e) {
            return Result.failure("Revocation failed: " + e.getMessage());
        }
    }

    /**
     * The client; {@code display.participant_type} tells the authority this is a catalog, not an agent, so it
     * registers the federated catalog as a {@code Catalog} participant.
     */
    private JsonObject client() {
        return Json.createObjectBuilder()
                .add("key", Json.createObjectBuilder()
                        .add("proof", "httpsig")
                        .add("cert", signer.identity().certificateBase64()))
                .add("class_id", classId)
                .add("display", Json.createObjectBuilder().add("participant_type", PARTICIPANT_TYPE))
                .build();
    }

    private static JsonObject interact(String start, String callbackUri, String nonce) {
        return Json.createObjectBuilder()
                .add("start", Json.createArrayBuilder().add(start))
                .add("finish", Json.createObjectBuilder()
                        .add("method", "push")
                        .add("uri", callbackUri)
                        .add("nonce", nonce)
                        .add("hash_method", "sha-256"))
                .build();
    }

    private Result<GnapResponse> send(String method, String url, JsonObject json, String authorization) {
        var body = json == null ? new byte[0] : json.toString().getBytes(StandardCharsets.UTF_8);
        try (var response = http.execute(signed(method, url, body, authorization))) {
            var text = response.body() == null ? "" : response.body().string();
            GnapResponse parsed;
            try (var reader = Json.createReader(new StringReader(text))) {
                parsed = GnapResponse.parse(reader.readObject());
            } catch (JsonException | IllegalStateException | IllegalArgumentException | ClassCastException | NullPointerException e) {
                return Result.failure("%s %s answered %d without a GNAP response".formatted(method, url, response.code()));
            }
            if (parsed.kind() == GnapResponse.Kind.ERROR) {
                return Result.failure("%s %s answered %d: %s".formatted(method, url, response.code(), parsed.error()));
            }
            if (!response.isSuccessful()) {
                return Result.failure("%s %s answered %d".formatted(method, url, response.code()));
            }
            return Result.success(parsed);
        } catch (IOException e) {
            return Result.failure("%s %s failed: %s".formatted(method, url, e.getMessage()));
        }
    }

    private Request signed(String method, String url, byte[] body, String authorization) {
        var builder = new Request.Builder().url(url).method(method, RequestBody.create(body, JSON));
        signer.sign(method, url, body, authorization).forEach(builder::header);
        if (authorization != null) {
            builder.header("Authorization", authorization);
        }
        return builder.build();
    }

    static String trim(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
