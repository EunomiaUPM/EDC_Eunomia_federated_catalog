package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.common.store.Versioned;
import es.upm.eunomia.catalog.gnap.InteractionHash;
import es.upm.eunomia.catalog.gnap.Secrets;
import es.upm.eunomia.catalog.gnap.httpsig.ClientKey;
import org.eclipse.edc.spi.result.Result;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * A grant an agent asked the gate for, and everything needed to carry it on. Immutable: each step of its life is a
 * method that answers the next state, and the store refuses it if the grant changed meanwhile.
 * <p>
 * {@code purposes} is what the issued tokens cover; {@code requested} what the open interaction asks for. They differ
 * while an approved grant is being widened: its tokens keep working and, if that fails, it stays as it was. Tokens
 * are held as hashes only.
 */
public record GateGrant(String id, String participantContextId, Set<Purpose> purposes, Set<Purpose> requested, State state,
                        Client client, Interaction interaction, Continuation continuation, Holder holder, Tokens tokens,
                        String reason, Instant createdAt, Instant updatedAt, long version) implements Versioned<GateGrant> {

    public GateGrant {
        purposes = Set.copyOf(purposes);
        requested = Set.copyOf(requested);
    }

    public enum State {
        /** Waiting for the wallet's presentation. */
        AWAITING_PRESENTATION,
        /** Presentation verified: waiting for the signed continuation. */
        PRESENTED,
        /** Tokens issued, no interaction open. */
        APPROVED,
        /** The presentation was refused or did not verify. */
        REJECTED,
        /** Ended by the agent, the operator or a lost credential. */
        REVOKED
    }

    /** Who asked: {@code keyJson} is its {@code client.key}, which every later call must be signed with. */
    public record Client(String keyJson, String displayName, String classId) {

        Result<ClientKey> key() {
            return ClientKey.parse(JsonText.object(keyJson).orElse(null));
        }
    }

    /**
     * The interaction under way, or the last one. {@code grantEndpoint} is the URL the request was sent to, part of
     * the hash; {@code finishUri} where the agent is told the outcome; {@code verificationState} and
     * {@code verificationNonce} tie the wallet's presentation to it; {@code interactRef} is what the agent continues
     * with, null until the presentation verifies.
     */
    public record Interaction(String grantEndpoint, String finishUri, String clientNonce, String hashMethod, String serverNonce,
                              String verificationState, String verificationNonce, String interactRef, Instant startedAt) {

        static final Duration LIFETIME = Duration.ofMinutes(10);

        /** A new interaction, with fresh nonces, that will end at {@code finish}. */
        static Interaction start(String grantEndpoint, InteractionRequest finish, Instant now) {
            return new Interaction(grantEndpoint, finish.finishUri(), finish.clientNonce(), finish.hashMethod(), Secrets.random(),
                    UUID.randomUUID().toString(), Secrets.random(), null, now);
        }

        boolean expired(Instant now) {
            return startedAt.plus(LIFETIME).isBefore(now);
        }

        /** The hash that proves to the agent that the outcome comes from this gate. */
        String hash() {
            return InteractionHash.compute(hashMethod, clientNonce, serverNonce, interactRef, grantEndpoint);
        }

        private Interaction withInteractRef(String interactRef) {
            return new Interaction(grantEndpoint, finishUri, clientNonce, hashMethod, serverNonce, verificationState,
                    verificationNonce, interactRef, startedAt);
        }
    }

    /** Where the agent continues the grant; the token changes at every step. */
    public record Continuation(String id, String tokenHash) {

        private Continuation withToken(String token) {
            return new Continuation(id, token == null ? null : Secrets.hash(token));
        }
    }

    /**
     * Who presented, once verified: when the first of its credentials expires (null for never), the status entries to
     * check again as stored, and when they were last known to be good.
     */
    public record Holder(String did, Instant credentialExpiresAt, String statusEntries, Instant verifiedAt) {

        static final Holder NONE = new Holder(null, null, null, null);
    }

    /** The access token and the one that manages it, whose expiry is the end of the grant. */
    public record Tokens(String accessHash, Instant accessExpiresAt, String manageId, String manageHash, Instant manageExpiresAt) {

        static final Tokens NONE = new Tokens(null, null, null, null, null);

        private Tokens forgotten() {
            return new Tokens(null, accessExpiresAt, manageId, null, manageExpiresAt);
        }
    }

    /** A new grant, waiting for the wallet of the agent. */
    static GateGrant requested(String participantContextId, Client client, Set<Purpose> purposes, Interaction interaction,
                               String continueToken, Instant now) {
        var continuation = new Continuation(UUID.randomUUID().toString(), Secrets.hash(continueToken));
        return new GateGrant(UUID.randomUUID().toString(), participantContextId, Set.of(), purposes, State.AWAITING_PRESENTATION,
                client, interaction, continuation, Holder.NONE, Tokens.NONE, null, now, now, 0);
    }

    /** Whether its tokens were issued and not revoked, also while more is being asked for. */
    public boolean active() {
        return tokens.manageId() != null && state != State.REVOKED && state != State.REJECTED;
    }

    public boolean covers(Purpose purpose) {
        return active() && purposes.contains(purpose);
    }

    /** Whether approving what is asked for would enroll an agent this grant had not enrolled yet. */
    boolean startsEnrollment() {
        return requested.contains(Purpose.ENROLL) && !purposes.contains(Purpose.ENROLL);
    }

    /** Asks for {@code purposes} on the same grant, with an interaction of its own. */
    GateGrant modified(Set<Purpose> purposes, Interaction interaction, String continueToken, Instant now) {
        return new GateGrant(id, participantContextId, this.purposes, purposes, State.AWAITING_PRESENTATION, client, interaction,
                continuation.withToken(continueToken), holder, tokens, reason, createdAt, now, version);
    }

    /** The holder presented what was asked: the agent may continue with {@code interactRef}. */
    GateGrant presented(Holder holder, String interactRef, Instant now) {
        return new GateGrant(id, participantContextId, purposes, requested, State.PRESENTED, client,
                interaction.withInteractRef(interactRef), continuation, holder, tokens, reason, createdAt, now, version);
    }

    /** What was asked for is granted, under new tokens. */
    GateGrant approved(Tokens tokens, String continueToken, Instant now) {
        return new GateGrant(id, participantContextId, requested, Set.of(), State.APPROVED, client,
                interaction.withInteractRef(null), continuation.withToken(continueToken), holder, tokens, reason, createdAt, now, version);
    }

    /** Ends the open interaction: a new grant is rejected, one being widened goes back to what it had. */
    GateGrant rejected(String reason, Instant now) {
        return new GateGrant(id, participantContextId, purposes, active() ? Set.of() : requested,
                active() ? State.APPROVED : State.REJECTED, client, interaction.withInteractRef(null), continuation, holder, tokens,
                reason, createdAt, now, version);
    }

    GateGrant rotated(Tokens tokens, Instant now) {
        return new GateGrant(id, participantContextId, purposes, requested, state, client, interaction, continuation, holder,
                tokens, reason, createdAt, now, version);
    }

    /** Ends the grant: none of its tokens works any more. */
    GateGrant revoked(String reason, Instant now) {
        return new GateGrant(id, participantContextId, purposes, requested, State.REVOKED, client, interaction,
                continuation.withToken(null), holder, tokens.forgotten(), reason, createdAt, now, version);
    }

    /** Its credentials were checked again and still stand. */
    GateGrant reverified(Instant now) {
        var checked = new Holder(holder.did(), holder.credentialExpiresAt(), holder.statusEntries(), now);
        return new GateGrant(id, participantContextId, purposes, requested, state, client, interaction, continuation, checked,
                tokens, reason, createdAt, updatedAt, version);
    }

    @Override
    public GateGrant withVersion(long version) {
        return new GateGrant(id, participantContextId, purposes, requested, state, client, interaction, continuation, holder,
                tokens, reason, createdAt, updatedAt, version);
    }
}
