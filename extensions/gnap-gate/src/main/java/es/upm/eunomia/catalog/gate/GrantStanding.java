package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.Instants;

import java.time.Clock;
import java.time.Duration;

/** Whether a grant still holds, from what is stored of it: no network, so it can be asked on every call. */
class GrantStanding {

    private final Duration statusGrace;
    private final Clock clock;

    GrantStanding(Duration statusGrace, Clock clock) {
        this.statusGrace = statusGrace;
        this.clock = clock;
    }

    /** Whether the grant is active, has not ended and rests on credentials in force. */
    boolean live(GateGrant grant) {
        var end = grant.tokens().manageExpiresAt();
        return grant.active() && end != null && Instants.pending(end, clock.instant()) && credentialsStand(grant);
    }

    /** Whether the credentials have not expired and their status is recent enough. */
    boolean credentialsStand(GateGrant grant) {
        return Instants.pending(grant.holder().credentialExpiresAt(), clock.instant())
                && (grant.holder().verifiedAt() == null || checkedWithinGrace(grant));
    }

    /** Whether the status of the credentials was last known to be good within the grace period. */
    boolean checkedWithinGrace(GateGrant grant) {
        var verifiedAt = grant.holder().verifiedAt();
        return verifiedAt != null && !verifiedAt.plus(statusGrace).isBefore(clock.instant());
    }
}
