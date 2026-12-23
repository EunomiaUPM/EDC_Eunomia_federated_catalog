package es.upm.eunomia.catalog.gate;

import jakarta.json.Json;
import jakarta.json.JsonObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

/** What the gate answers to an agent, in the shape of RFC 9635, section 3. */
class GrantResponses {

    private final GateEndpoints endpoints;
    private final AccessPolicy accesses;
    private final Supplier<String> verifierId;

    /** {@code verifierId}: the OID4VP client id the catalog asks for presentations as. */
    GrantResponses(GateEndpoints endpoints, AccessPolicy accesses, Supplier<String> verifierId) {
        this.endpoints = endpoints;
        this.accesses = accesses;
        this.verifierId = verifierId;
    }

    /** An interaction starts: the link for the wallet and where to continue once it ends. */
    JsonObject pending(GateGrant grant, String continueToken) {
        var interaction = grant.interaction();
        var link = "openid4vp://authorize?client_id=%s&request_uri=%s&request_uri_method=post"
                .formatted(encode(verifierId.get()), encode(endpoints.presentationRequest(interaction.verificationState())));
        return Json.createObjectBuilder()
                .add("continue", continuation(grant, continueToken))
                .add("interact", Json.createObjectBuilder().add("oid4vp", link).add("finish", interaction.serverNonce()))
                .add("instance_id", grant.id())
                .build();
    }

    /** The grant is approved: its tokens, and where to ask for more. */
    JsonObject approved(GateGrant grant, String continueToken, TokenIssuer.Issued tokens, Instant now) {
        return Json.createObjectBuilder()
                .add("continue", continuation(grant, continueToken))
                .add("access_token", accessToken(grant, tokens, now))
                .build();
    }

    /** The tokens were replaced. */
    JsonObject rotated(GateGrant grant, TokenIssuer.Issued tokens, Instant now) {
        return Json.createObjectBuilder().add("access_token", accessToken(grant, tokens, now)).build();
    }

    private JsonObject continuation(GateGrant grant, String token) {
        return Json.createObjectBuilder()
                .add("uri", endpoints.continuation(grant.continuation().id()))
                .add("access_token", Json.createObjectBuilder().add("value", token))
                .build();
    }

    private JsonObject accessToken(GateGrant grant, TokenIssuer.Issued issued, Instant now) {
        var tokens = grant.tokens();
        return Json.createObjectBuilder()
                .add("value", issued.access())
                .add("manage", Json.createObjectBuilder()
                        .add("uri", endpoints.management(tokens.manageId()))
                        .add("access_token", Json.createObjectBuilder()
                                .add("value", issued.manage())
                                .add("expires_in", seconds(now, tokens.manageExpiresAt()))))
                .add("access", accesses.granted(grant.purposes()))
                .add("expires_in", seconds(now, tokens.accessExpiresAt()))
                .build();
    }

    private static long seconds(Instant now, Instant until) {
        return Math.max(0, Duration.between(now, until).toSeconds());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
