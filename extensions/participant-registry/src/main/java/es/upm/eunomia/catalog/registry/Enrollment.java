package es.upm.eunomia.catalog.registry;

import es.upm.eunomia.catalog.common.store.Versioned;
import es.upm.eunomia.catalog.spi.Consent;

import java.time.Instant;

/**
 * An agent in the catalog, by its {@link Consent}. One per participant context and agent DID. Every change is a new
 * record; {@code version} guards concurrent ones from several replicas.
 * <p>
 * {@code dspUrl} is the endpoint found on the consent's origin, null until then; {@code reason} says why the agent is
 * not crawled; {@code enrolledAt} is when it last consented.
 */
public record Enrollment(Consent consent, State state, String dspUrl, String reason, Instant enrolledAt, LastCrawl lastCrawl,
                         Instant updatedAt, long version) implements Versioned<Enrollment> {

    public enum State {
        /** Consent recorded, DSP endpoint not resolved yet: not crawled. */
        RESOLVING,
        /** In the crawler's directory; the crawl grant is requested from here. */
        ACTIVE,
        /** Consent withdrawn or lost; the node is gone and the crawl grant is being revoked. */
        WITHDRAWING,
        /** Withdrawn and cleaned up; kept as history until the agent enrolls again. */
        WITHDRAWN
    }

    /** When the agent was last crawled well, null if never, and the error of a later attempt, null if none. */
    public record LastCrawl(Instant at, String error) {
        static final LastCrawl NONE = new LastCrawl(null, null);
    }

    /** A fresh start from {@code consent}, whatever was known of the agent before. */
    static Enrollment requested(Consent consent, Instant now) {
        return new Enrollment(consent, State.RESOLVING, null, null, now, LastCrawl.NONE, now, 0);
    }

    Enrollment active(String dspUrl, Instant now) {
        return new Enrollment(consent, State.ACTIVE, dspUrl, null, enrolledAt, lastCrawl, now, version);
    }

    /** Still {@link State#RESOLVING}, with the reason to show. */
    Enrollment unresolved(String reason, Instant now) {
        return new Enrollment(consent, State.RESOLVING, dspUrl, reason, enrolledAt, lastCrawl, now, version);
    }

    Enrollment withdrawing(String reason, Instant now) {
        return new Enrollment(consent, State.WITHDRAWING, dspUrl, reason, enrolledAt, lastCrawl, now, version);
    }

    Enrollment withdrawn(Instant now) {
        return new Enrollment(consent, State.WITHDRAWN, dspUrl, reason, enrolledAt, lastCrawl, now, version);
    }

    /** The same consent, now held by {@code grantId} (an earlier grant of the agent was revoked). */
    Enrollment rebound(String grantId, Instant expiresAt, Instant now) {
        var moved = new Consent(consent.participantContextId(), consent.did(), consent.displayName(), consent.origin(), grantId, expiresAt);
        return renewed(moved, now);
    }

    /** The agent consented again without having moved: only the consent changes. */
    Enrollment renewed(Consent consent, Instant now) {
        return new Enrollment(consent, state, dspUrl, reason, enrolledAt, lastCrawl, now, version);
    }

    /** The outcome of a crawl; a failed one keeps the time of the last good one. */
    Enrollment crawled(boolean success, String error, Instant now) {
        var crawl = success ? new LastCrawl(now, null) : new LastCrawl(lastCrawl.at(), error);
        return new Enrollment(consent, state, dspUrl, reason, enrolledAt, crawl, updatedAt, version);
    }

    @Override
    public Enrollment withVersion(long version) {
        return new Enrollment(consent, state, dspUrl, reason, enrolledAt, lastCrawl, updatedAt, version);
    }

    /** Whether the catalog may show and crawl this agent. */
    public boolean current() {
        return state == State.ACTIVE;
    }

    /** Whether {@code consent} can go on where this one was: the agent is crawled well and is still at the same place. */
    boolean continuesWith(Consent consent) {
        return current() && lastCrawl.error() == null && this.consent.origin().equals(consent.origin());
    }

    /** Whether the agent consented again after its last good crawl, which may have left the crawl grant useless. */
    boolean renewedSinceCrawl() {
        return current() && lastCrawl.at() != null && updatedAt.isAfter(lastCrawl.at());
    }

    /** Whether the agent is out, or on its way. */
    boolean leaving() {
        return state == State.WITHDRAWING || state == State.WITHDRAWN;
    }

    public String participantContextId() {
        return consent.participantContextId();
    }

    public String did() {
        return consent.did();
    }
}
