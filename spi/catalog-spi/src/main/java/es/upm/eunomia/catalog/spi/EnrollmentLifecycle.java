package es.upm.eunomia.catalog.spi;

import org.eclipse.edc.spi.result.Result;

import java.time.Instant;

/**
 * What the gate tells the participant registry about enrollment grants (G1), and the one thing the registry tells
 * back: that the operator threw an agent out ({@link OperatorWithdrawalListener}).
 */
public interface EnrollmentLifecycle {

    /**
     * Records a consent without leaving the process, so it can share the transaction of the grant that holds it;
     * {@link #activate} follows once that is committed. Repeating it for the same grant changes nothing.
     */
    Result<Void> record(Consent consent);

    /** Makes the agent of a recorded consent a crawl target; the registry retries it by itself if it cannot yet. */
    void activate(String participantContextId, String did);

    /** Moves the enrollment held by {@code grantId} to {@code successorId}, another enrollment grant of the agent. */
    Result<Void> rebind(String grantId, String successorId, Instant expiresAt);

    /** Withdraws the enrollment held by {@code grantId}, if any. */
    Result<Void> withdrawByGrant(String grantId, String reason);

    /** Calls {@code listener} before an agent is withdrawn by the operator. */
    void onOperatorWithdrawal(OperatorWithdrawalListener listener);

    /** Told which enrollment grant stands behind an agent the operator is withdrawing. */
    @FunctionalInterface
    interface OperatorWithdrawalListener {
        void withdrawing(String grantId, String reason);
    }
}
