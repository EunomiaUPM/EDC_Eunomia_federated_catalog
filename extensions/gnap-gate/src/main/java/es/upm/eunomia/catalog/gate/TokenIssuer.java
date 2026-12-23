package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.Instants;
import es.upm.eunomia.catalog.gnap.Secrets;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Makes the tokens of a grant. Their values go to the agent once; the grant keeps their hashes. */
class TokenIssuer {

    private final Duration accessLifetime;

    TokenIssuer(Duration accessLifetime) {
        this.accessLifetime = accessLifetime;
    }

    /** New tokens and how the grant keeps them. */
    record Issued(String access, String manage, GateGrant.Tokens stored) {
    }

    /** Tokens for a grant that ends at {@code grantExpiresAt}; its management URI stays the same if it had one. */
    Issued issue(GateGrant grant, Instant grantExpiresAt, Instant now) {
        var manageId = grant.tokens().manageId() != null ? grant.tokens().manageId() : UUID.randomUUID().toString();
        var access = Secrets.random();
        var manage = Secrets.random();
        return new Issued(access, manage, new GateGrant.Tokens(Secrets.hash(access),
                Instants.earliest(now.plus(accessLifetime), grantExpiresAt), manageId, Secrets.hash(manage), grantExpiresAt));
    }
}
