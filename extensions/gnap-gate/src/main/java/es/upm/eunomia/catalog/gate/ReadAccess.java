package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.gnap.Secrets;

import java.time.Clock;
import java.util.Optional;

/** Who may read the federated catalog (G3): the bearer of an access token of a grant that covers it. */
public class ReadAccess {

    private final GateGrantStore grants;
    private final GrantStanding standing;
    private final Clock clock;

    ReadAccess(GateGrantStore grants, GrantStanding standing, Clock clock) {
        this.grants = grants;
        this.standing = standing;
        this.clock = clock;
    }

    /** The grant that lets the bearer of {@code accessToken} read now, if any. */
    public Optional<GateGrant> reader(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            return Optional.empty();
        }
        var now = clock.instant();
        return grants.findByAccessTokenHash(Secrets.hash(accessToken))
                .filter(grant -> grant.covers(Purpose.READ))
                .filter(grant -> grant.tokens().accessExpiresAt() != null && grant.tokens().accessExpiresAt().isAfter(now))
                .filter(standing::credentialsStand);
    }
}
