package es.upm.eunomia.catalog.gate.oid4vp;

import es.upm.eunomia.catalog.gnap.jose.Jws;
import es.upm.eunomia.catalog.spi.CatalogIdentity;
import jakarta.json.Json;
import jakarta.json.JsonObject;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

/** The request objects wallets answer (OID4VP 1.0, section 5), signed with the catalog's key so they know who asks. */
public class PresentationRequests {

    private static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final String FORMAT = "jwt_vc_json";

    private final CatalogIdentity identity;
    private final Clock clock;

    public PresentationRequests(CatalogIdentity identity, Clock clock) {
        this.identity = identity;
        this.clock = clock;
    }

    /**
     * What to ask for: credentials of every type in {@code types}, sent to {@code responseUri}. {@code nonce} and
     * {@code state} come back with the presentation; {@code walletNonce} goes back to the wallet, null if it sent none.
     */
    public record Request(List<String> types, String nonce, String state, String responseUri, String walletNonce) {
    }

    /** The client id of the catalog, which presentations are addressed to. */
    public String clientId() {
        return "decentralized_identifier:" + identity.did();
    }

    /** The request object as a signed JWT. */
    public String signed(Request request) {
        var now = clock.instant().getEpochSecond();
        var claims = Json.createObjectBuilder()
                .add("iss", clientId())
                .add("aud", "https://self-issued.me/v2")
                .add("nonce", request.nonce())
                .add("iat", now)
                .add("exp", now + LIFETIME.toSeconds())
                .add("client_id", clientId())
                .add("response_type", "vp_token")
                .add("response_mode", "direct_post")
                .add("response_uri", request.responseUri())
                .add("state", request.state())
                .add("dcql_query", dcql(request.types()))
                .add("client_metadata", Json.createObjectBuilder().add("vp_formats_supported", formats()));
        if (request.walletNonce() != null && !request.walletNonce().isBlank()) {
            claims.add("wallet_nonce", request.walletNonce());
        }
        return identity.sign("oauth-authz-req+jwt", claims.build());
    }

    private static JsonObject formats() {
        return Json.createObjectBuilder()
                .add(FORMAT, Json.createObjectBuilder().add("alg_values", Json.createArrayBuilder(Jws.ALGORITHMS)))
                .build();
    }

    /** One query per type, named after it. */
    private static JsonObject dcql(List<String> types) {
        var credentials = Json.createArrayBuilder();
        types.forEach(type -> credentials.add(Json.createObjectBuilder()
                .add("id", type)
                .add("format", FORMAT)
                .add("meta", Json.createObjectBuilder()
                        .add("type_values", Json.createArrayBuilder().add(Json.createArrayBuilder().add(type))))));
        return Json.createObjectBuilder().add("credentials", credentials).build();
    }
}
