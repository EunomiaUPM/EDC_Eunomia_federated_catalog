package es.upm.eunomia.catalog.gnap;

import jakarta.json.JsonObject;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * The catalog side of GNAP4DS: the credential from the authority (onboarding) and, per peer, the grant that gives the
 * access token the crawler sends.
 * <p>
 * A peer grant goes: request with an OID4VP interaction, the wallet presents the authority credential, the peer
 * pushes {@code interact_ref} and {@code hash} to the callback, the catalog checks the hash and continues the
 * request, and the peer answers with the access token and its management token. The token is rotated with the
 * management token while it lives; after that, or after a failure, a new grant starts. Grants are keyed by
 * participant context and peer DID and written conditionally, so one replica runs each.
 */
public class GnapGrantService {

    private static final Base64.Encoder B64URL = Base64.getUrlEncoder().withoutPadding();

    private final GnapClient client;
    private final FafnirWallet wallet;
    private final GnapGrantStore store;
    private final Function<String, String> gateDiscovery;
    private final Executor executor;
    private final Monitor monitor;
    private final Clock clock;
    private final String callbackUrl;
    private final Duration refreshMargin;
    private final Duration retryAfter;

    public GnapGrantService(GnapClient client, FafnirWallet wallet, GnapGrantStore store, Function<String, String> gateDiscovery,
                            Executor executor, Monitor monitor, Clock clock, String callbackUrl, Duration refreshMargin,
                            Duration retryAfter) {
        this.client = client;
        this.wallet = wallet;
        this.store = store;
        this.gateDiscovery = gateDiscovery;
        this.executor = executor;
        this.monitor = monitor;
        this.clock = clock;
        this.callbackUrl = GnapClient.trim(callbackUrl);
        this.refreshMargin = refreshMargin;
        this.retryAfter = retryAfter;
    }

    // ===== onboarding =================================================================================================

    /**
     * Makes sure the wallet holds a valid {@code vcType} credential, asking the authority for one with the
     * certificate as the only proof ({@code method: cert}) when it does not.
     */
    public Result<Void> onboard(String authorityGateUrl, String vcConfiguration, String vcType) {
        var held = wallet.holdsCredential(vcType, clock.instant());
        if (held.failed()) {
            return Result.failure(held.getFailureDetail());
        }
        if (held.getContent()) {
            monitor.info("Onboarding: the wallet already holds a %s credential".formatted(vcType));
            return Result.success();
        }
        var response = client.requestCredential(authorityGateUrl, vcConfiguration, callbackUrl + "/onboarding-" + UUID.randomUUID(),
                UUID.randomUUID().toString());
        if (response.failed()) {
            return Result.failure("Credential request refused: " + response.getFailureDetail());
        }
        if (response.getContent().kind() != GnapResponse.Kind.CREDENTIAL) {
            return Result.failure("The authority did not issue at once (answered %s); certificate-only requests need "
                    .formatted(response.getContent().kind()) + "is_cert_allowed and auto_approve_cert in its config");
        }
        var received = wallet.receiveCredential(response.getContent().credentialUri());
        if (received.failed()) {
            return Result.failure("The wallet did not take the credential: " + received.getFailureDetail());
        }
        monitor.info("Onboarding: %s credential issued by %s and stored in the wallet".formatted(vcType, authorityGateUrl));
        return Result.success();
    }

    // ===== peer grants ================================================================================================

    /** Starts a grant with the peer in the background unless one is valid or under way. */
    public void requestAsync(String participantContextId, String peerId, String baseUrl, String dspBase) {
        executor.execute(() -> {
            try {
                var result = ensureGrant(participantContextId, peerId, baseUrl, dspBase);
                if (result.failed()) {
                    monitor.warning("GNAP grant with %s failed: %s".formatted(peerId, result.getFailureDetail()));
                }
            } catch (RuntimeException e) {
                monitor.severe("GNAP grant with %s failed".formatted(peerId), e);
            }
        });
    }

    /**
     * Runs a grant with the peer unless it holds a usable one or another one is under way. Returns once the peer
     * answered: approved at once, or waiting for the presentation the wallet has just sent (the callback completes
     * it).
     */
    public Result<Void> ensureGrant(String participantContextId, String peerId, String baseUrl, String dspBase) {
        var now = clock.instant();
        var current = store.find(participantContextId, peerId).orElse(null);
        if (current != null && (current.accessValid(now) || current.manageValid(now))) {
            return Result.success();
        }
        if (current != null && current.state() == GnapGrant.State.PENDING && current.updatedAt().plus(retryAfter).isAfter(now)) {
            return Result.success();
        }
        String gateUrl;
        try {
            gateUrl = gateDiscovery.apply(baseUrl);
        } catch (RuntimeException e) {
            return Result.failure("No GNAP gate for %s: %s".formatted(baseUrl, e.getMessage()));
        }
        var nonce = UUID.randomUUID().toString();
        var fresh = GnapGrant.pending(participantContextId, peerId, baseUrl, dspBase, gateUrl, UUID.randomUUID().toString(), nonce, now);
        var claimed = current == null ? store.create(fresh) : store.update(current, fresh);
        if (claimed.isEmpty()) {
            return Result.success(); // another replica started it
        }
        var grant = claimed.get();
        monitor.info("GNAP grant with %s requested at %s".formatted(peerId, gateUrl));

        var response = client.requestAccess(gateUrl, GnapClient.catalogAccess(dspBase), callbackUrl + "/" + grant.callbackId(), nonce);
        if (response.failed()) {
            return fail(grant, response.getFailureDetail());
        }
        var answer = response.getContent();
        return switch (answer.kind()) {
            case TOKEN -> approve(grant, answer.accessToken());
            case PENDING -> present(grant, answer);
            case PROCESSING -> store.update(grant, grant.waiting(null, answer.continuation().uri(), answer.continuation().token(), clock.instant()))
                    .<Result<Void>>map(g -> Result.success()).orElseGet(() -> Result.failure("grant changed meanwhile"));
            default -> fail(grant, "unexpected answer " + answer.kind());
        };
    }

    private Result<Void> present(GnapGrant grant, GnapResponse answer) {
        if (answer.oid4vpUri() == null || answer.asNonce() == null) {
            return fail(grant, "the peer asked for no OID4VP presentation");
        }
        // stored before the wallet presents: the peer pushes the callback as soon as it has verified the presentation
        var waiting = store.update(grant, grant.waiting(answer.asNonce(), answer.continuation().uri(), answer.continuation().token(), clock.instant()));
        if (waiting.isEmpty()) {
            return Result.failure("grant changed meanwhile");
        }
        var presented = wallet.present(answer.oid4vpUri());
        if (presented.failed()) {
            var latest = store.find(grant.participantContextId(), grant.peerId()).orElse(waiting.get());
            if (latest.state() == GnapGrant.State.PENDING) {
                return fail(latest, "the wallet did not present: " + presented.getFailureDetail());
            }
            return Result.failure("the wallet did not present: " + presented.getFailureDetail());
        }
        monitor.info("GNAP grant with %s: credential presented, waiting for the peer".formatted(grant.peerId()));
        return Result.success();
    }

    /** The peer finished the interaction: checks the hash and continues the grant. Unknown ids fail. */
    public Result<Void> onCallback(String callbackId, JsonObject body) {
        var found = store.findByCallbackId(callbackId);
        if (found.isEmpty()) {
            return Result.failure("unknown grant");
        }
        var grant = found.get();
        if (grant.state() != GnapGrant.State.PENDING || grant.continueUri() == null) {
            return Result.failure("grant not waiting for an interaction");
        }
        if (body.containsKey("rejected")) {
            fail(grant, "the peer rejected the presentation: " + body.getString("rejected", "?"));
            return Result.success();
        }
        var interactRef = body.getString("interact_ref", null);
        var hash = body.getString("hash", null);
        if (interactRef == null || hash == null) {
            return Result.failure("callback without interact_ref and hash");
        }
        var expected = interactionHash(grant.clientNonce(), grant.asNonce(), interactRef, grant.gateUrl());
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), hash.getBytes(StandardCharsets.UTF_8))) {
            fail(grant, "callback hash mismatch");
            return Result.failure("hash mismatch");
        }
        var response = client.continueGrant(grant.continueUri(), grant.continueToken(), interactRef);
        if (response.failed()) {
            return fail(grant, response.getFailureDetail());
        }
        if (response.getContent().kind() != GnapResponse.Kind.TOKEN) {
            return fail(grant, "continuation answered " + response.getContent().kind());
        }
        return approve(grant, response.getContent().accessToken());
    }

    /** GNAP interaction hash: base64url SHA-256 of client nonce, server nonce, interact_ref and grant endpoint. */
    static String interactionHash(String clientNonce, String asNonce, String interactRef, String grantEndpoint) {
        try {
            var input = String.join("\n", clientNonce, asNonce, interactRef, grantEndpoint);
            return B64URL.encodeToString(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ===== tokens =====================================================================================================

    /**
     * The access token for a request to the peer: the stored one while it lives beyond the refresh margin, rotated
     * with the management token when it does not. Without a usable grant it fails and starts one in the background
     * (with {@code baseUrl}/{@code dspBase} when known), so the next crawl finds it.
     */
    public Result<String> token(String participantContextId, String peerId, String baseUrl, String dspBase) {
        var now = clock.instant();
        var grant = store.find(participantContextId, peerId).orElse(null);
        if (grant != null && grant.accessValid(now.plus(refreshMargin))) {
            return Result.success(grant.accessToken());
        }
        if (grant != null && grant.manageValid(now)) {
            var rotated = rotate(grant);
            if (rotated.succeeded()) {
                return rotated;
            }
            monitor.warning("GNAP token with %s not rotated: %s".formatted(peerId, rotated.getFailureDetail()));
            // the management token is of no use any more: a new grant has to replace it
            grant = store.update(grant, grant.failed("rotation failed: " + rotated.getFailureDetail(), now)).orElse(grant);
        }
        var base = baseUrl != null ? baseUrl : grant != null ? grant.baseUrl() : null;
        var dsp = dspBase != null ? dspBase : grant != null ? grant.dspBase() : null;
        if (base == null || dsp == null) {
            return Result.failure("no GNAP grant with %s and nowhere known to ask for one".formatted(peerId));
        }
        requestAsync(participantContextId, peerId, base, dsp);
        var state = grant == null ? "none yet" : grant.state() == GnapGrant.State.FAILED ? "failed: " + grant.error() : "expired or under way";
        return Result.failure("no GNAP token for %s (%s); a grant was requested".formatted(peerId, state));
    }

    private Result<String> rotate(GnapGrant grant) {
        var response = client.rotate(grant.manageUri(), grant.manageToken());
        if (response.failed()) {
            return Result.failure(response.getFailureDetail());
        }
        if (response.getContent().kind() != GnapResponse.Kind.TOKEN) {
            return Result.failure("rotation answered " + response.getContent().kind());
        }
        var rotated = grant.approved(response.getContent().accessToken(), clock.instant());
        var stored = store.update(grant, rotated);
        if (stored.isEmpty()) {
            // another replica rotated it at the same time: the peer keeps only the newest token, take the stored one
            return store.find(grant.participantContextId(), grant.peerId())
                    .filter(g -> g.accessValid(clock.instant()))
                    .map(g -> Result.success(g.accessToken()))
                    .orElseGet(() -> Result.failure("rotated concurrently"));
        }
        monitor.debug(() -> "GNAP token with %s rotated".formatted(grant.peerId()));
        return Result.success(rotated.accessToken());
    }

    /** Revokes the peer's token (best effort) and forgets the grant. */
    public void revoke(String participantContextId, String peerId) {
        store.find(participantContextId, peerId).ifPresent(grant -> {
            if (grant.manageValid(clock.instant())) {
                var revoked = client.revoke(grant.manageUri(), grant.manageToken());
                if (revoked.failed()) {
                    monitor.warning("GNAP token with %s not revoked: %s".formatted(peerId, revoked.getFailureDetail()));
                }
            }
            store.delete(participantContextId, peerId);
            monitor.info("GNAP grant with %s dropped".formatted(peerId));
        });
    }

    private Result<Void> approve(GnapGrant grant, GnapResponse.AccessToken token) {
        if (store.update(grant, grant.approved(token, clock.instant())).isEmpty()) {
            return Result.failure("grant changed meanwhile");
        }
        monitor.info("GNAP grant with %s approved, token valid for %s s".formatted(grant.peerId(), token.expiresIn()));
        return Result.success();
    }

    private Result<Void> fail(GnapGrant grant, String error) {
        store.update(grant, grant.failed(error, clock.instant()));
        return Result.failure(error);
    }

    // ===== gate discovery =============================================================================================

    /** The access endpoint of a gate, as ds-protocol finds it when the DID document advertises none. */
    public static String defaultGate(String baseUrl) {
        return GnapClient.trim(baseUrl) + "/api/v1/gate/access";
    }
}
