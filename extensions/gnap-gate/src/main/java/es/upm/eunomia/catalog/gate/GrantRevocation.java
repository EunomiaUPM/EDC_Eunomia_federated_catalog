package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.spi.EnrollmentLifecycle;
import org.eclipse.edc.spi.monitor.Monitor;

import java.time.Clock;
import java.util.Comparator;
import java.util.Optional;

/**
 * Ends grants, whoever wants them ended: the agent, the operator or an expired credential. An agent may hold several
 * enrollment grants, so it leaves the catalog only with the last one.
 */
class GrantRevocation {

    private final GateGrantStore grants;
    private final EnrollmentLifecycle enrollments;
    private final GrantStanding standing;
    private final Monitor monitor;
    private final Clock clock;

    GrantRevocation(GateGrantStore grants, EnrollmentLifecycle enrollments, GrantStanding standing, Monitor monitor, Clock clock) {
        this.grants = grants;
        this.enrollments = enrollments;
        this.standing = standing;
        this.monitor = monitor;
        this.clock = clock;
    }

    /** Revokes the grant {@code grantId}, if there is one. */
    void revoke(String grantId, String reason) {
        grants.find(grantId).ifPresent(grant -> revoke(grant, reason));
    }

    void revoke(GateGrant grant, String reason) {
        if (grant.active()) {
            grants.save(grant, grant.revoked(reason, clock.instant()));
            monitor.info("grant %s of %s revoked (%s): %s".formatted(grant.id(), grant.holder().did(), grant.purposes(), reason));
        }
        if (grant.purposes().contains(Purpose.ENROLL)) {
            endEnrollment(grant, reason);
        }
    }

    private void endEnrollment(GateGrant grant, String reason) {
        var outcome = successor(grant)
                .map(next -> enrollments.rebind(grant.id(), next.id(), next.tokens().manageExpiresAt()))
                .orElseGet(() -> enrollments.withdrawByGrant(grant.id(), reason));
        if (outcome.failed()) {
            monitor.warning("enrollment of %s not updated: %s".formatted(grant.holder().did(), outcome.getFailureDetail()));
        }
    }

    /** Another live enrollment grant of the same agent, the one that lasts longest. */
    private Optional<GateGrant> successor(GateGrant revoked) {
        if (revoked.holder().did() == null) {
            return Optional.empty();
        }
        return grants.activeOf(revoked.participantContextId(), revoked.holder().did()).stream()
                .filter(grant -> !grant.id().equals(revoked.id()) && grant.covers(Purpose.ENROLL) && standing.live(grant))
                .max(Comparator.comparing(grant -> grant.tokens().manageExpiresAt()));
    }
}
