package es.upm.eunomia.catalog.registry;

import es.upm.eunomia.catalog.common.Urls;
import es.upm.eunomia.catalog.spi.Consent;
import es.upm.eunomia.catalog.spi.EnrollmentLifecycle;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Decides who is in the catalog. What cannot be finished at once (an endpoint that does not answer, an agent that
 * cannot be told its grant is over) stays in the enrollment's state for the {@link EnrollmentReconciler}.
 */
public class EnrollmentService implements EnrollmentLifecycle {

    private final EnrollmentStore store;
    private final CrawlTargets targets;
    private final Function<String, Result<String>> dspResolver;
    private final Monitor monitor;
    private final Clock clock;
    private final boolean httpsRequired;
    private final List<OperatorWithdrawalListener> operatorWithdrawals = new CopyOnWriteArrayList<>();

    /** {@code dspResolver}: the DSP endpoint of the agent at an origin; {@code httpsRequired}: refuse plain http agents. */
    public EnrollmentService(EnrollmentStore store, CrawlTargets targets, Function<String, Result<String>> dspResolver,
                             Monitor monitor, Clock clock, boolean httpsRequired) {
        this.store = store;
        this.targets = targets;
        this.dspResolver = dspResolver;
        this.monitor = monitor;
        this.clock = clock;
        this.httpsRequired = httpsRequired;
    }

    /**
     * An agent that enrolls again from the same place keeps its enrollment and its crawl grant, now held by the new
     * grant; from another one, or after a failed crawl, it starts over.
     */
    @Override
    public Result<Void> record(Consent consent) {
        if (!Urls.isAllowed(consent.origin(), httpsRequired)) {
            return Result.failure("the agent's origin %s is not https".formatted(consent.origin()));
        }
        var current = store.find(consent.participantContextId(), consent.did()).orElse(null);
        if (current != null && consent.grantId().equals(current.consent().grantId())) {
            return Result.success();
        }
        if (current != null && current.continuesWith(consent)) {
            return hold(current, current.renewed(consent, clock.instant()));
        }
        if (store.save(current, Enrollment.requested(consent, clock.instant())).isEmpty()) {
            return changed(consent.did());
        }
        if (current != null && current.current()) {
            targets.suspend(consent.participantContextId(), consent.did()); // back once the new origin is resolved
        }
        monitor.info("Enrollment of %s (%s) from %s recorded".formatted(consent.did(), consent.displayName(), consent.origin()));
        return Result.success();
    }

    @Override
    public void activate(String participantContextId, String did) {
        store.find(participantContextId, did).ifPresent(this::activate);
    }

    /** Resolves the DSP endpoint and makes the agent a crawl target; nothing to do in any other state. */
    void activate(Enrollment enrollment) {
        if (enrollment.state() != Enrollment.State.RESOLVING) {
            return;
        }
        var endpoint = dspResolver.apply(enrollment.consent().origin()).compose(url -> Urls.isAllowed(url, httpsRequired)
                ? Result.success(url) : Result.failure("DSP endpoint %s is not https".formatted(url)));
        if (endpoint.failed()) {
            monitor.warning("DSP endpoint of %s not resolved: %s".formatted(enrollment.did(), endpoint.getFailureDetail()));
            store.save(enrollment, enrollment.unresolved(endpoint.getFailureDetail(), clock.instant()));
            return;
        }
        store.save(enrollment, enrollment.active(endpoint.getContent(), clock.instant())).ifPresent(active -> {
            targets.add(active);
            monitor.info("%s enrolled, crawled at %s".formatted(active.did(), active.dspUrl()));
        });
    }

    @Override
    public Result<Void> rebind(String grantId, String successorId, Instant expiresAt) {
        var current = store.findByGrant(grantId).orElse(null);
        if (current == null || current.leaving()) {
            return Result.success();
        }
        return hold(current, current.rebound(successorId, expiresAt, clock.instant()));
    }

    /** Puts another enrollment grant of the agent behind its enrollment. */
    private Result<Void> hold(Enrollment current, Enrollment next) {
        if (store.save(current, next).isEmpty()) {
            return changed(current.did());
        }
        monitor.info("Enrollment of %s now held by grant %s".formatted(next.did(), next.consent().grantId()));
        return Result.success();
    }

    @Override
    public Result<Void> withdrawByGrant(String grantId, String reason) {
        return store.findByGrant(grantId).map(e -> withdraw(e, reason)).orElseGet(Result::success);
    }

    @Override
    public void onOperatorWithdrawal(OperatorWithdrawalListener listener) {
        operatorWithdrawals.add(listener);
    }

    /** Throws an agent out: whoever holds its enrollment grant is told first, so that the grant ends too. */
    public Result<Void> withdrawByOperator(Enrollment enrollment, String reason) {
        operatorWithdrawals.forEach(listener -> listener.withdrawing(enrollment.consent().grantId(), reason));
        return store.find(enrollment.participantContextId(), enrollment.did())
                .map(current -> withdraw(current, reason))
                .orElseGet(Result::success);
    }

    /** Hides the agent at once, then stops crawling it; fails while the agent cannot be told, to be retried. */
    Result<Void> withdraw(Enrollment enrollment, String reason) {
        if (enrollment.state() == Enrollment.State.WITHDRAWN) {
            return Result.success();
        }
        if (enrollment.state() == Enrollment.State.WITHDRAWING) {
            return finishWithdrawal(enrollment);
        }
        var hidden = store.save(enrollment, enrollment.withdrawing(reason, clock.instant()));
        if (hidden.isEmpty()) {
            return changed(enrollment.did());
        }
        monitor.info("Enrollment of %s withdrawn: %s".formatted(enrollment.did(), reason));
        return finishWithdrawal(hidden.get());
    }

    Result<Void> finishWithdrawal(Enrollment enrollment) {
        var removed = targets.remove(enrollment);
        if (removed.failed()) {
            return Result.failure("crawl grant of %s not revoked yet: %s".formatted(enrollment.did(), removed.getFailureDetail()));
        }
        store.save(enrollment, enrollment.withdrawn(clock.instant()));
        return Result.success();
    }

    /**
     * Records the outcome of the crawler's last visit; lost on a concurrent change, as the next one comes soon. An
     * agent that consented again and then cannot be crawled starts over: it may have been reinstalled, and know
     * nothing of the grant that was kept.
     */
    public void crawled(String participantContextId, String did, boolean success, String error) {
        var enrollment = store.find(participantContextId, did).filter(Enrollment::current).orElse(null);
        if (enrollment == null) {
            return;
        }
        if (success || !enrollment.renewedSinceCrawl()) {
            store.save(enrollment, enrollment.crawled(success, error, clock.instant()));
        } else if (store.save(enrollment, Enrollment.requested(enrollment.consent(), clock.instant())).isPresent()) {
            targets.suspend(participantContextId, did);
            monitor.info("%s not crawled after enrolling again (%s): starting over".formatted(did, error));
        }
    }

    /** The enrollment of the agent, in any state. */
    public Optional<Enrollment> find(String participantContextId, String did) {
        return store.find(participantContextId, did);
    }

    /** The enrollments of the participant context, in every state. */
    public List<Enrollment> all(String participantContextId) {
        return store.all(participantContextId);
    }

    private static Result<Void> changed(String did) {
        return Result.failure("the enrollment of %s changed meanwhile".formatted(did));
    }
}
