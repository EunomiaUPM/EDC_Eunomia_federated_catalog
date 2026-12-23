package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.crawl.store.InMemoryCrawlGrantStore;
import es.upm.eunomia.catalog.gnap.AccessRight;
import es.upm.eunomia.catalog.gnap.GateDiscovery;
import es.upm.eunomia.catalog.gnap.GnapClient;
import es.upm.eunomia.catalog.gnap.GnapResponse;
import es.upm.eunomia.catalog.gnap.InteractionHash;
import es.upm.eunomia.catalog.spi.CrawlAccess;
import es.upm.eunomia.catalog.spi.CredentialWallet;
import jakarta.json.Json;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CrawlGrantTest {

    private static final String CTX = "did:jwk:catalog";
    private static final String PEER = "did:jwk:provider";
    private static final String BASE = "http://127.0.0.1:1200";
    private static final String DSP = BASE + "/dsp/current";
    private static final CrawlTarget TARGET = new CrawlTarget(CTX, PEER, BASE, DSP);
    private static final String GATE = BASE + "/api/v1/gate/access";

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-21T12:00:00Z"));
    private final GnapClient client = mock(GnapClient.class);
    private final CredentialWallet wallet = mock(CredentialWallet.class);
    private final GateDiscovery gates = mock(GateDiscovery.class);
    private final Monitor monitor = mock(Monitor.class);
    private final CrawlGrantStore store = new InMemoryCrawlGrantStore();
    private final CrawlGrantRequester requester = new CrawlGrantRequester(client, gates, wallet, store, monitor, clock,
            "http://127.0.0.1:8383/gnap/callback/", Duration.ofSeconds(120));
    private final CrawlGrantCallback callback = new CrawlGrantCallback(client, store, monitor, clock);
    private final CrawlGrantService access = new CrawlGrantService(requester, client, store, Runnable::run, monitor, clock);
    private final CrawlTokenSource tokens = new CrawlTokenSource(client, store, target -> access.request(target, null), monitor,
            clock, Duration.ofSeconds(60));

    @BeforeEach
    void theGateIsWhereAgentsHaveIt() {
        when(gates.find(BASE)).thenReturn(GATE);
    }

    // ===== grants ====================================================================================================

    @Test
    void storesTheContinuationBeforeTheWalletPresents() {
        when(client.requestAccess(eq(GATE), any(), anyString(), anyString())).thenReturn(Result.success(pending("openid4vp://p")));
        var seenByWallet = new AtomicReference<CrawlGrant>();
        when(wallet.present("openid4vp://p")).thenAnswer(i -> {
            seenByWallet.set(store.find(CTX, PEER).orElseThrow());
            return Result.success();
        });

        assertThat(requester.ensure(TARGET, null).succeeded()).isTrue();

        var grant = seenByWallet.get();
        assertThat(grant.state()).isEqualTo(CrawlAccess.State.PENDING);
        assertThat(grant.interaction().serverNonce()).isEqualTo("as-nonce");
        assertThat(grant.interaction().continueUri()).isEqualTo("http://peer/continue");
        assertThat(grant.gateUrl()).isEqualTo(GATE);
        verify(client).requestAccess(eq(GATE), eq(Json.createArrayBuilder().add(AccessRight.of(AccessRight.DATASET, DSP + "/catalog/datasets")).build()),
                eq("http://127.0.0.1:8383/gnap/callback/" + grant.interaction().callbackId()), eq(grant.interaction().clientNonce()));
    }

    @Test
    void callbackWithTheRightHashContinuesAndApproves() {
        startPendingGrant();
        var grant = store.find(CTX, PEER).orElseThrow();
        when(client.continueGrant("http://peer/continue", "cont", "ref")).thenReturn(Result.success(token("tok", 3600L)));

        var hash = InteractionHash.compute("sha-256", grant.interaction().clientNonce(), "as-nonce", "ref", GATE);
        var result = callback.finish(grant.interaction().callbackId(), Json.createObjectBuilder().add("interact_ref", "ref").add("hash", hash).build());

        assertThat(result.succeeded()).isTrue();
        var approved = store.find(CTX, PEER).orElseThrow();
        assertThat(approved.state()).isEqualTo(CrawlAccess.State.APPROVED);
        assertThat(approved.tokens().accessToken()).isEqualTo("tok");
        assertThat(approved.tokens().accessExpiresAt()).isEqualTo(clock.instant().plusSeconds(3600));
        assertThat(approved.tokens().manageUri()).isEqualTo("http://peer/manage");
    }

    @Test
    void callbackWithAWrongHashFailsTheGrantWithoutContinuing() {
        startPendingGrant();
        var grant = store.find(CTX, PEER).orElseThrow();

        var result = callback.finish(grant.interaction().callbackId(), Json.createObjectBuilder().add("interact_ref", "ref").add("hash", "forged").build());

        assertThat(result.failed()).isTrue();
        assertThat(store.find(CTX, PEER).orElseThrow().state()).isEqualTo(CrawlAccess.State.FAILED);
        verify(client, never()).continueGrant(any(), any(), any());
    }

    @Test
    void rejectedPresentationFailsTheGrant() {
        startPendingGrant();
        var grant = store.find(CTX, PEER).orElseThrow();

        callback.finish(grant.interaction().callbackId(), Json.createObjectBuilder().add("rejected", "missing credential").build());

        assertThat(store.find(CTX, PEER).orElseThrow().error()).contains("missing credential");
    }

    @Test
    void callbackForAnUnknownGrantFails() {
        assertThat(callback.finish("nope", Json.createObjectBuilder().build()).getFailureDetail()).isEqualTo("unknown grant");
    }

    @Test
    void interactionHashMatchesTheGnapFormula() {
        // base64url(sha256("client-nonce\nas-nonce\ninteract-ref\n<grant endpoint>")), computed independently
        assertThat(InteractionHash.compute("sha-256", "client-nonce", "as-nonce", "interact-ref", "https://peer.example/api/v1/gate/access"))
                .isEqualTo("Q7O7dji_nybSuLjAbQ8amcQ57-YaMVX0Y9YGzeZ0S9I");
    }

    @Test
    void doesNotAskAgainWhileAGrantIsUsableOrUnderWay() {
        startPendingGrant();
        requester.ensure(TARGET, null);
        verify(client).requestAccess(any(), any(), any(), any()); // only the first one

        clock.advance(Duration.ofSeconds(121));
        requester.ensure(TARGET, null); // given up after the retry delay: asked again
        verify(client, org.mockito.Mockito.times(2)).requestAccess(any(), any(), any(), any());
    }

    @Test
    void approvedAtOnceIsStoredWithoutPresenting() {
        when(client.requestAccess(any(), any(), any(), any())).thenReturn(Result.success(token("tok", 3600L)));

        requester.ensure(TARGET, null);

        assertThat(store.find(CTX, PEER).orElseThrow().tokens().accessToken()).isEqualTo("tok");
        verify(wallet, never()).present(any());
    }

    @Test
    void aRefusedRequestLeavesAFailedGrant() {
        when(client.requestAccess(any(), any(), any(), any())).thenReturn(Result.failure("answered 400: request_denied"));

        assertThat(requester.ensure(TARGET, null).failed()).isTrue();
        assertThat(store.find(CTX, PEER).orElseThrow().error()).contains("request_denied");
    }

    @Test
    void aGrantAnotherReplicaStartedIsLeftToIt() {
        store.save(null, CrawlGrant.requested(TARGET, GATE, "other", "n", clock.instant()));

        assertThat(requester.ensure(TARGET, null).succeeded()).isTrue();
        verify(client, never()).requestAccess(any(), any(), any(), any());
    }

    // ===== tokens ====================================================================================================

    @Test
    void returnsTheStoredTokenWhileItLives() {
        approve("tok", 3600L);

        assertThat(tokens.token(TARGET).getContent()).isEqualTo("tok");
        verify(client, never()).rotate(any(), any());
    }

    @Test
    void rotatesTheTokenCloseToItsExpiry() {
        approve("tok", 3600L);
        clock.advance(Duration.ofSeconds(3550));
        when(client.rotate("http://peer/manage", "mng")).thenReturn(Result.success(token("tok2", 3600L)));

        assertThat(tokens.token(TARGET).getContent()).isEqualTo("tok2");
        assertThat(store.find(CTX, PEER).orElseThrow().tokens().accessToken()).isEqualTo("tok2");
        assertThat(store.find(CTX, PEER).orElseThrow().tokens().manageToken()).isEqualTo("mng"); // kept: rotation sent no new one
    }

    @Test
    void startsANewGrantWhenRotationFails() {
        approve("tok", 3600L);
        clock.advance(Duration.ofSeconds(3700));
        when(client.rotate(any(), any())).thenReturn(Result.failure("answered 400: invalid_rotation"));
        when(client.requestAccess(any(), any(), any(), any())).thenReturn(Result.success(pending("openid4vp://p")));
        when(wallet.present(any())).thenReturn(Result.success());

        var result = tokens.token(TARGET);

        assertThat(result.failed()).isTrue();
        assertThat(result.getFailureDetail()).contains("a grant was requested");
        assertThat(store.find(CTX, PEER).orElseThrow().state()).isEqualTo(CrawlAccess.State.PENDING);
    }

    @Test
    void revokingDropsTheGrant() {
        approve("tok", 3600L);
        when(client.revoke("http://peer/manage", "mng")).thenReturn(Result.success());

        assertThat(access.revoke(CTX, PEER).succeeded()).isTrue();

        verify(client).revoke("http://peer/manage", "mng");
        assertThat(store.find(CTX, PEER)).isEmpty();
    }

    @Test
    void aRevocationThePeerDidNotHearIsKeptToRetry() {
        approve("tok", 3600L);
        when(client.revoke("http://peer/manage", "mng")).thenReturn(Result.failure("connection refused"));

        assertThat(access.revoke(CTX, PEER).failed()).isTrue();

        assertThat(store.find(CTX, PEER)).isPresent();
    }

    @Test
    void aGrantForAnotherDestinationIsReplaced() {
        approve("tok", 3600L);
        when(client.revoke("http://peer/manage", "mng")).thenReturn(Result.success());
        when(client.requestAccess(any(), any(), any(), any())).thenReturn(Result.success(token("tok2", 3600L)));

        requester.ensure(new CrawlTarget(CTX, PEER, BASE, "http://peer/dsp/other/"), null);

        verify(client).revoke("http://peer/manage", "mng");
        assertThat(store.find(CTX, PEER).orElseThrow().target().dspUrl()).isEqualTo("http://peer/dsp/other");
        assertThat(store.find(CTX, PEER).orElseThrow().tokens().accessToken()).isEqualTo("tok2");
    }

    @Test
    void aGrantFromBeforeTheEnrollmentIsReplaced() {
        approve("tok", 3600L);
        when(client.revoke("http://peer/manage", "mng")).thenReturn(Result.success());
        when(client.requestAccess(any(), any(), any(), any())).thenReturn(Result.success(token("tok2", 3600L)));

        requester.ensure(TARGET, clock.instant().plusSeconds(1));

        assertThat(store.find(CTX, PEER).orElseThrow().tokens().accessToken()).isEqualTo("tok2");
    }

    @Test
    void aCurrentGrantForTheSameDestinationIsKept() {
        approve("tok", 3600L);

        assertThat(requester.ensure(TARGET, clock.instant()).succeeded()).isTrue();

        verify(client, times(1)).requestAccess(any(), any(), any(), any()); // the first grant only
    }

    // ===== helpers ===================================================================================================

    private void startPendingGrant() {
        when(client.requestAccess(any(), any(), any(), any())).thenReturn(Result.success(pending("openid4vp://p")));
        when(wallet.present(any())).thenReturn(Result.success());
        requester.ensure(TARGET, null);
    }

    private void approve(String value, Long expiresIn) {
        startPendingGrant();
        var grant = store.find(CTX, PEER).orElseThrow();
        when(client.continueGrant(any(), any(), any())).thenReturn(Result.success(token(value, expiresIn)));
        var hash = InteractionHash.compute("sha-256", grant.interaction().clientNonce(), "as-nonce", "ref", GATE);
        callback.finish(grant.interaction().callbackId(), Json.createObjectBuilder().add("interact_ref", "ref").add("hash", hash).build());
    }

    private static GnapResponse pending(String oid4vp) {
        return new GnapResponse(GnapResponse.Kind.PENDING, null, null, new GnapResponse.Continuation("http://peer/continue", "cont", null),
                oid4vp, "as-nonce", null);
    }

    private static GnapResponse token(String value, Long expiresIn) {
        var manage = "tok".equals(value) ? "http://peer/manage" : null;
        return new GnapResponse(GnapResponse.Kind.TOKEN, new GnapResponse.AccessToken(value, expiresIn, manage,
                manage == null ? null : "mng", manage == null ? null : 604800L), null, null, null, null, null);
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
