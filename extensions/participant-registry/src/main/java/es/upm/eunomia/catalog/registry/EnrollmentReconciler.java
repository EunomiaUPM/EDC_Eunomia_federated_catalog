package es.upm.eunomia.catalog.registry;

import es.upm.eunomia.catalog.common.Instants;
import org.eclipse.edc.spi.monitor.Monitor;

import java.time.Clock;
import java.util.stream.Collectors;

/**
 * Brings the crawler in line with the enrollments, again and again: resolves pending endpoints, restores lost nodes and
 * grants, ends enrollments that expired, finishes withdrawals and drops nodes nobody enrolled.
 */
public class EnrollmentReconciler {

    private final EnrollmentService enrollments;
    private final EnrollmentStore store;
    private final CrawlTargets targets;
    private final Monitor monitor;
    private final Clock clock;

    public EnrollmentReconciler(EnrollmentService enrollments, EnrollmentStore store, CrawlTargets targets, Monitor monitor, Clock clock) {
        this.enrollments = enrollments;
        this.store = store;
        this.targets = targets;
        this.monitor = monitor;
        this.clock = clock;
    }

    /** One pass; an enrollment that fails does not stop the others. */
    public void reconcile(String participantContextId) {
        for (var enrollment : store.pending()) {
            try {
                reconcile(enrollment);
            } catch (RuntimeException e) {
                monitor.warning("Reconciling the enrollment of %s failed: %s".formatted(enrollment.did(), e.getMessage()));
            }
        }
        targets.retain(participantContextId, store.all(participantContextId).stream()
                .filter(Enrollment::current).map(Enrollment::did).collect(Collectors.toSet()));
    }

    private void reconcile(Enrollment enrollment) {
        if (!enrollment.leaving() && !Instants.pending(enrollment.consent().expiresAt(), clock.instant())) {
            enrollments.withdraw(enrollment, "enrollment expired");
            return;
        }
        switch (enrollment.state()) {
            case RESOLVING -> enrollments.activate(enrollment);
            case ACTIVE -> targets.add(enrollment);
            case WITHDRAWING -> enrollments.finishWithdrawal(enrollment);
            case WITHDRAWN -> {
                // history
            }
        }
    }
}
