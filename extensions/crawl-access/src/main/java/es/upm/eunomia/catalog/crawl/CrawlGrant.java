package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.common.Instants;
import es.upm.eunomia.catalog.common.store.Versioned;
import es.upm.eunomia.catalog.gnap.GnapResponse;
import es.upm.eunomia.catalog.spi.CrawlAccess.State;

import java.time.Instant;

/**
 * The catalog's grant with one agent: how far it got and, once approved, its tokens. One per participant context and
 * agent DID. Every change is a new record; {@code version} guards concurrent ones from several replicas.
 */
public record CrawlGrant(CrawlTarget target, State state, String gateUrl, Interaction interaction, Tokens tokens,
                         String error, Instant updatedAt, long version) implements Versioned<CrawlGrant> {

    /**
     * The open interaction: the id in the callback URL, both nonces of the interaction hash, and where to continue once
     * the agent has called back.
     */
    public record Interaction(String callbackId, String clientNonce, String serverNonce, String continueUri, String continueToken) {

        private Interaction closed() {
            return new Interaction(callbackId, clientNonce, serverNonce, null, null);
        }
    }

    /** The access token the crawler sends and the management token that rotates or revokes it. */
    public record Tokens(String accessToken, Instant accessExpiresAt, String manageUri, String manageToken, Instant manageExpiresAt) {
        public static final Tokens NONE = new Tokens(null, null, null, null, null);
    }

    /** A grant about to be requested at {@code gateUrl}. */
    public static CrawlGrant requested(CrawlTarget target, String gateUrl, String callbackId, String clientNonce, Instant now) {
        return new CrawlGrant(target, State.PENDING, gateUrl, new Interaction(callbackId, clientNonce, null, null, null),
                Tokens.NONE, null, now, 0);
    }

    /** The agent answered and waits for a presentation, or is still thinking ({@code serverNonce} null). */
    public CrawlGrant waiting(String serverNonce, GnapResponse.Continuation continuation, Instant now) {
        var open = new Interaction(interaction.callbackId(), interaction.clientNonce(), serverNonce, continuation.uri(), continuation.token());
        return new CrawlGrant(target, State.PENDING, gateUrl, open, Tokens.NONE, null, now, version);
    }

    /** New tokens; a rotation that brings no management token keeps the one there was. */
    public CrawlGrant approved(GnapResponse.AccessToken token, Instant now) {
        var renewed = token.manageUri() != null
                ? new Tokens(token.value(), after(now, token.expiresIn()), token.manageUri(), token.manageToken(), after(now, token.manageExpiresIn()))
                : new Tokens(token.value(), after(now, token.expiresIn()), tokens.manageUri(), tokens.manageToken(), tokens.manageExpiresAt());
        return new CrawlGrant(target, State.APPROVED, gateUrl, interaction.closed(), renewed, null, now, version);
    }

    /** The grant came to nothing; {@code error} says why. */
    public CrawlGrant failed(String error, Instant now) {
        return new CrawlGrant(target, State.FAILED, gateUrl, interaction.closed(), Tokens.NONE, error, now, version);
    }

    @Override
    public CrawlGrant withVersion(long version) {
        return new CrawlGrant(target, state, gateUrl, interaction, tokens, error, updatedAt, version);
    }

    /** Whether the access token can still be sent at {@code at}. */
    boolean accessValid(Instant at) {
        return state == State.APPROVED && tokens.accessToken() != null && Instants.pending(tokens.accessExpiresAt(), at);
    }

    /** Whether the management token can still rotate or revoke at {@code at}. */
    boolean manageValid(Instant at) {
        return state == State.APPROVED && tokens.manageUri() != null && tokens.manageToken() != null
                && Instants.pending(tokens.manageExpiresAt(), at);
    }

    /** Whether the agent's callback is expected. */
    boolean awaitsCallback() {
        return state == State.PENDING && interaction.continueUri() != null;
    }

    private static Instant after(Instant now, Long seconds) {
        return seconds == null ? null : now.plusSeconds(seconds);
    }
}
