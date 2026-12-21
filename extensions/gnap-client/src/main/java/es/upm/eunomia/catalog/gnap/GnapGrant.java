package es.upm.eunomia.catalog.gnap;

import java.time.Instant;

/**
 * The catalog's grant with one peer: how far it got and, once approved, the access token the crawler sends and the
 * management token that rotates it. One per participant context and peer DID; {@code version} guards concurrent
 * updates from several replicas.
 */
public record GnapGrant(String participantContextId, String peerId, State state, String baseUrl, String dspBase,
                        String gateUrl, String callbackId, String clientNonce, String asNonce, String continueUri,
                        String continueToken, String accessToken, Instant accessExpiresAt, String manageUri,
                        String manageToken, Instant manageExpiresAt, String error, Instant updatedAt, long version) {

    public enum State { PENDING, APPROVED, FAILED }

    static GnapGrant pending(String participantContextId, String peerId, String baseUrl, String dspBase, String gateUrl,
                             String callbackId, String clientNonce, Instant now) {
        return new GnapGrant(participantContextId, peerId, State.PENDING, baseUrl, dspBase, gateUrl, callbackId, clientNonce,
                null, null, null, null, null, null, null, null, null, now, 0);
    }

    GnapGrant waiting(String asNonce, String continueUri, String continueToken, Instant now) {
        return new GnapGrant(participantContextId, peerId, State.PENDING, baseUrl, dspBase, gateUrl, callbackId, clientNonce,
                asNonce, continueUri, continueToken, null, null, null, null, null, null, now, version);
    }

    GnapGrant approved(GnapResponse.AccessToken token, Instant now) {
        var manageUri = token.manageUri() != null ? token.manageUri() : this.manageUri;
        var manageToken = token.manageUri() != null ? token.manageToken() : this.manageToken;
        var manageExpiresAt = token.manageUri() != null ? at(now, token.manageExpiresIn()) : this.manageExpiresAt;
        return new GnapGrant(participantContextId, peerId, State.APPROVED, baseUrl, dspBase, gateUrl, callbackId, clientNonce,
                asNonce, null, null, token.value(), at(now, token.expiresIn()), manageUri, manageToken, manageExpiresAt,
                null, now, version);
    }

    GnapGrant failed(String error, Instant now) {
        return new GnapGrant(participantContextId, peerId, State.FAILED, baseUrl, dspBase, gateUrl, callbackId, clientNonce,
                asNonce, null, null, null, null, null, null, null, error, now, version);
    }

    boolean accessValid(Instant at) {
        return state == State.APPROVED && accessToken != null && (accessExpiresAt == null || accessExpiresAt.isAfter(at));
    }

    boolean manageValid(Instant at) {
        return state == State.APPROVED && manageUri != null && manageToken != null
                && (manageExpiresAt == null || manageExpiresAt.isAfter(at));
    }

    private static Instant at(Instant now, Long seconds) {
        return seconds == null ? null : now.plusSeconds(seconds);
    }
}
