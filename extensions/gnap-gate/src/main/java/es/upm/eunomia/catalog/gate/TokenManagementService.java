package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.gnap.httpsig.SignedRequest;
import jakarta.json.JsonObject;

import java.time.Clock;

/** Step 4: the agent manages its tokens (RFC 9635, section 6): new ones before they expire, or an end to the grant. */
public class TokenManagementService {

    private final GateGrantStore grants;
    private final ClientAuthentication authentication;
    private final TokenIssuer tokens;
    private final GrantStanding standing;
    private final GrantRevocation revocation;
    private final GrantResponses responses;
    private final GateEndpoints endpoints;
    private final Clock clock;

    TokenManagementService(GateGrantStore grants, ClientAuthentication authentication, TokenIssuer tokens, GrantStanding standing,
                           GrantRevocation revocation, GrantResponses responses, GateEndpoints endpoints, Clock clock) {
        this.grants = grants;
        this.authentication = authentication;
        this.tokens = tokens;
        this.standing = standing;
        this.revocation = revocation;
        this.responses = responses;
        this.endpoints = endpoints;
        this.clock = clock;
    }

    /** Replaces both tokens; the grant still ends when it did. */
    public JsonObject rotate(String manageId, SignedRequest request) {
        var grant = authenticated(manageId, request, "invalid_rotation");
        if (!standing.live(grant)) {
            throw GateException.invalidRotation("the grant is no longer valid");
        }
        var now = clock.instant();
        var issued = tokens.issue(grant, grant.tokens().manageExpiresAt(), now);
        var rotated = grants.save(grant, grant.rotated(issued.stored(), now))
                .orElseThrow(() -> GateException.changed("invalid_rotation"));
        return responses.rotated(rotated, issued, now);
    }

    /** The agent gives the grant up; its enrollment ends too unless another grant of its holds it. */
    public void revoke(String manageId, SignedRequest request) {
        revocation.revoke(authenticated(manageId, request, "invalid_request"), "revoked by the agent");
    }

    private GateGrant authenticated(String manageId, SignedRequest request, String errorCode) {
        var grant = grants.findByManageId(manageId).orElseThrow(() -> GateException.unknown(errorCode, "unknown token"));
        authentication.require(grant, grant.tokens().manageHash(), request, endpoints.management(manageId));
        return grant;
    }
}
