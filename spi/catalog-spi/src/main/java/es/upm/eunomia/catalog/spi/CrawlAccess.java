package es.upm.eunomia.catalog.spi;

import org.eclipse.edc.spi.result.Result;

import java.time.Instant;
import java.util.Optional;

/**
 * The access the catalog needs to crawl an enrolled agent (G2): a grant the agent decides on, run and renewed without
 * the agent's operator. The participant registry starts it on enrollment and drops it on withdrawal.
 */
public interface CrawlAccess {

    /**
     * Starts, in the background, a grant with the agent for its DSP catalog at {@code dspUrl}, unless one for that
     * destination approved since {@code enrolledAt} is valid or under way.
     */
    void request(String participantContextId, String did, String baseUrl, String dspUrl, Instant enrolledAt);

    /** Revokes the agent's token and forgets the grant; fails while the agent cannot be told, to be retried. */
    Result<Void> revoke(String participantContextId, String did);

    /** The grant with the agent, if any. */
    Optional<Status> status(String participantContextId, String did);

    /** How far a crawl grant got. */
    enum State { PENDING, APPROVED, FAILED }

    /** A grant as status views show it; {@code error} is set when it failed. */
    record Status(State state, String error, Instant updatedAt, Instant accessExpiresAt) {
    }
}
