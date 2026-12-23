package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.Instants;
import es.upm.eunomia.catalog.gate.oid4vp.StatusCheck;
import es.upm.eunomia.catalog.gate.oid4vp.StatusEntry;
import es.upm.eunomia.catalog.gate.oid4vp.StatusListChecker;
import org.eclipse.edc.spi.monitor.Monitor;

import java.time.Clock;

/**
 * Checks from time to time that the active grants still deserve to be: it ends the ones past their date and the ones
 * whose credentials were revoked, were suspended or could not be checked for longer than the grace period.
 */
public class GrantRevalidation {

    private final GateGrantStore grants;
    private final StatusListChecker statusLists;
    private final GrantStanding standing;
    private final GrantRevocation revocation;
    private final Monitor monitor;
    private final Clock clock;

    GrantRevalidation(GateGrantStore grants, StatusListChecker statusLists, GrantStanding standing, GrantRevocation revocation,
                      Monitor monitor, Clock clock) {
        this.grants = grants;
        this.statusLists = statusLists;
        this.standing = standing;
        this.revocation = revocation;
        this.monitor = monitor;
        this.clock = clock;
    }

    /** Goes through every active grant; one that fails does not stop the others. */
    public void revalidate() {
        for (var grant : grants.active()) {
            try {
                revalidate(grant);
            } catch (RuntimeException e) {
                monitor.warning("revalidating grant %s failed: %s".formatted(grant.id(), e.getMessage()));
            }
        }
    }

    private void revalidate(GateGrant grant) {
        if (!Instants.pending(grant.tokens().manageExpiresAt(), clock.instant())) {
            revocation.revoke(grant, "expired");
            return;
        }
        var status = status(grant);
        if (status.valid()) {
            grants.save(grant, grant.reverified(clock.instant()));
        } else if (status.lost() || !standing.checkedWithinGrace(grant)) {
            revocation.revoke(grant, "credential " + status.detail());
        } else {
            monitor.warning("credential status of %s not checked: %s".formatted(grant.holder().did(), status.detail()));
        }
    }

    /** The first status of its credentials that is not good, or a valid one. */
    private StatusCheck status(GateGrant grant) {
        var entries = StatusEntry.fromJson(grant.holder().statusEntries());
        if (entries.failed()) {
            return StatusCheck.unknown(entries.getFailureDetail());
        }
        return entries.getContent().stream().map(statusLists::check).filter(check -> !check.valid()).findFirst()
                .orElse(StatusCheck.VALID);
    }
}
