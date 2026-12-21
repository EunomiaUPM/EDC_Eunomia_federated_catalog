package es.upm.eunomia.catalog.gnap;

import jakarta.json.Json;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GnapGrantServiceTest {

    private static final String CTX = "did:jwk:catalog";
    private static final String PEER = "did:jwk:provider";
    private static final String BASE = "http://127.0.0.1:1200";
    private static final String DSP = BASE + "/dsp/current";
    private static final String GATE = BASE + "/api/v1/gate/access";

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-21T12:00:00Z"));
    private final GnapClient client = mock(GnapClient.class);
    private final FafnirWallet wallet = mock(FafnirWallet.class);
    private final InMemoryGnapGrantStore store = new InMemoryGnapGrantStore();
    private final GnapGrantService service = new GnapGrantService(client, wallet, store, GnapGrantService::defaultGate,
            Runnable::run, mock(Monitor.class), clock, "http://127.0.0.1:8383/webhook/gnap/callback/", Duration.ofSeconds(60),
            Duration.ofSeconds(120));

    // ===== onboarding ================================================================================================

    @Test
    void onboardingRedeemsTheOfferedCredential() {
        when(wallet.holdsCredential(eq("DataSpaceParticipant"), any())).thenReturn(Result.success(false));
        when(client.requestCredential(eq("http://heimdall/api/v1/gate/access"), eq("DataSpaceParticipant_jwt_vc_json"), anyString(), anyString()))
                .thenReturn(Result.success(credential("offer://1")));
        when(wallet.receiveCredential("offer://1")).thenReturn(Result.success());

        assertThat(service.onboard("http://heimdall/api/v1/gate/access", "DataSpaceParticipant_jwt_vc_json", "DataSpaceParticipant").succeeded()).isTrue();
        verify(wallet).receiveCredential("offer://1");
    }

    @Test
    void onboardingIsSkippedWhenTheWalletHoldsTheCredential() {
        when(wallet.holdsCredential(eq("DataSpaceParticipant"), any())).thenReturn(Result.success(true));

        assertThat(service.onboard("http://heimdall/api/v1/gate/access", "X", "DataSpaceParticipant").succeeded()).isTrue();
        verify(client, never()).requestCredential(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void onboardingFailsWhenTheAuthorityDoesNotIssueAtOnce() {
        when(wallet.holdsCredential(any(), any())).thenReturn(Result.success(false));
        when(client.requestCredential(anyString(), anyString(), anyString(), anyString())).thenReturn(Result.success(pending("openid4vp://x")));

        assertThat(service.onboard("http://heimdall/api/v1/gate/access", "X", "Y").getFailureDetail()).contains("auto_approve_cert");
        verify(wallet, never()).receiveCredential(any());
    }

    // ===== grants ====================================================================================================

    @Test
    void storesTheContinuationBeforeTheWalletPresents() {
        when(client.requestAccess(eq(GATE), any(), anyString(), anyString())).thenReturn(Result.success(pending("openid4vp://p")));
        var seenByWallet = new AtomicReference<GnapGrant>();
        when(wallet.present("openid4vp://p")).thenAnswer(i -> {
            seenByWallet.set(store.find(CTX, PEER).orElseThrow());
            return Result.success();
        });

        assertThat(service.ensureGrant(CTX, PEER, BASE, DSP).succeeded()).isTrue();

        var grant = seenByWallet.get();
        assertThat(grant.state()).isEqualTo(GnapGrant.State.PENDING);
        assertThat(grant.asNonce()).isEqualTo("as-nonce");
        assertThat(grant.continueUri()).isEqualTo("http://peer/continue");
        assertThat(grant.gateUrl()).isEqualTo(GATE);
        verify(client).requestAccess(eq(GATE), eq(GnapClient.catalogAccess(DSP)),
                eq("http://127.0.0.1:8383/webhook/gnap/callback/" + grant.callbackId()), eq(grant.clientNonce()));
    }

    @Test
    void callbackWithTheRightHashContinuesAndApproves() {
        startPendingGrant();
        var grant = store.find(CTX, PEER).orElseThrow();
        when(client.continueGrant("http://peer/continue", "cont", "ref")).thenReturn(Result.success(token("tok", 3600L)));

        var hash = GnapGrantService.interactionHash(grant.clientNonce(), "as-nonce", "ref", GATE);
        var result = service.onCallback(grant.callbackId(), Json.createObjectBuilder().add("interact_ref", "ref").add("hash", hash).build());

        assertThat(result.succeeded()).isTrue();
        var approved = store.find(CTX, PEER).orElseThrow();
        assertThat(approved.state()).isEqualTo(GnapGrant.State.APPROVED);
        assertThat(approved.accessToken()).isEqualTo("tok");
        assertThat(approved.accessExpiresAt()).isEqualTo(clock.instant().plusSeconds(3600));
        assertThat(approved.manageUri()).isEqualTo("http://peer/manage");
    }

    @Test
    void callbackWithAWrongHashFailsTheGrantWithoutContinuing() {
        startPendingGrant();
        var grant = store.find(CTX, PEER).orElseThrow();

        var result = service.onCallback(grant.callbackId(), Json.createObjectBuilder().add("interact_ref", "ref").add("hash", "forged").build());

        assertThat(result.failed()).isTrue();
        assertThat(store.find(CTX, PEER).orElseThrow().state()).isEqualTo(GnapGrant.State.FAILED);
        verify(client, never()).continueGrant(any(), any(), any());
    }

    @Test
    void rejectedPresentationFailsTheGrant() {
        startPendingGrant();
        var grant = store.find(CTX, PEER).orElseThrow();

        service.onCallback(grant.callbackId(), Json.createObjectBuilder().add("rejected", "missing credential").build());

        assertThat(store.find(CTX, PEER).orElseThrow().error()).contains("missing credential");
    }

    @Test
    void callbackForAnUnknownGrantFails() {
        assertThat(service.onCallback("nope", Json.createObjectBuilder().build()).getFailureDetail()).isEqualTo("unknown grant");
    }

    @Test
    void interactionHashMatchesTheGnapFormula() {
        // base64url(sha256("client-nonce\nas-nonce\ninteract-ref\n<grant endpoint>")), computed independently
        assertThat(GnapGrantService.interactionHash("client-nonce", "as-nonce", "interact-ref", "https://peer.example/api/v1/gate/access"))
                .isEqualTo("Q7O7dji_nybSuLjAbQ8amcQ57-YaMVX0Y9YGzeZ0S9I");
    }

    @Test
    void doesNotAskAgainWhileAGrantIsUsableOrUnderWay() {
        startPendingGrant();
        service.ensureGrant(CTX, PEER, BASE, DSP);
        verify(client).requestAccess(any(), any(), any(), any()); // only the first one

        clock.advance(Duration.ofSeconds(121));
        service.ensureGrant(CTX, PEER, BASE, DSP); // given up after the retry delay: asked again
        verify(client, org.mockito.Mockito.times(2)).requestAccess(any(), any(), any(), any());
    }

    @Test
    void approvedAtOnceIsStoredWithoutPresenting() {
        when(client.requestAccess(any(), any(), any(), any())).thenReturn(Result.success(token("tok", 3600L)));

        service.ensureGrant(CTX, PEER, BASE, DSP);

        assertThat(store.find(CTX, PEER).orElseThrow().accessToken()).isEqualTo("tok");
        verify(wallet, never()).present(any());
    }

    @Test
    void aRefusedRequestLeavesAFailedGrant() {
        when(client.requestAccess(any(), any(), any(), any())).thenReturn(Result.failure("answered 400: request_denied"));

        assertThat(service.ensureGrant(CTX, PEER, BASE, DSP).failed()).isTrue();
        assertThat(store.find(CTX, PEER).orElseThrow().error()).contains("request_denied");
    }

    @Test
    void aGrantAnotherReplicaStartedIsLeftToIt() {
        store.create(GnapGrant.pending(CTX, PEER, BASE, DSP, GATE, "other", "n", clock.instant()));

        assertThat(service.ensureGrant(CTX, PEER, BASE, DSP).succeeded()).isTrue();
        verify(client, never()).requestAccess(any(), any(), any(), any());
    }

    // ===== tokens ====================================================================================================

    @Test
    void returnsTheStoredTokenWhileItLives() {
        approve("tok", 3600L);

        assertThat(service.token(CTX, PEER, null, null).getContent()).isEqualTo("tok");
        verify(client, never()).rotate(any(), any());
    }

    @Test
    void rotatesTheTokenCloseToItsExpiry() {
        approve("tok", 3600L);
        clock.advance(Duration.ofSeconds(3550));
        when(client.rotate("http://peer/manage", "mng")).thenReturn(Result.success(token("tok2", 3600L)));

        assertThat(service.token(CTX, PEER, null, null).getContent()).isEqualTo("tok2");
        assertThat(store.find(CTX, PEER).orElseThrow().accessToken()).isEqualTo("tok2");
        assertThat(store.find(CTX, PEER).orElseThrow().manageToken()).isEqualTo("mng"); // kept: rotation sent no new one
    }

    @Test
    void startsANewGrantWhenRotationFails() {
        approve("tok", 3600L);
        clock.advance(Duration.ofSeconds(3700));
        when(client.rotate(any(), any())).thenReturn(Result.failure("answered 400: invalid_rotation"));
        when(client.requestAccess(any(), any(), any(), any())).thenReturn(Result.success(pending("openid4vp://p")));
        when(wallet.present(any())).thenReturn(Result.success());

        var result = service.token(CTX, PEER, BASE, DSP);

        assertThat(result.failed()).isTrue();
        assertThat(result.getFailureDetail()).contains("a grant was requested");
        assertThat(store.find(CTX, PEER).orElseThrow().state()).isEqualTo(GnapGrant.State.PENDING);
    }

    @Test
    void withoutGrantAndAddressThereIsNothingToDo() {
        assertThat(service.token(CTX, PEER, null, null).getFailureDetail()).contains("nowhere known");
    }

    @Test
    void revokingDropsTheGrant() {
        approve("tok", 3600L);
        when(client.revoke("http://peer/manage", "mng")).thenReturn(Result.success());

        service.revoke(CTX, PEER);

        verify(client).revoke("http://peer/manage", "mng");
        assertThat(store.find(CTX, PEER)).isEmpty();
    }

    // ===== helpers ===================================================================================================

    private void startPendingGrant() {
        when(client.requestAccess(any(), any(), any(), any())).thenReturn(Result.success(pending("openid4vp://p")));
        when(wallet.present(any())).thenReturn(Result.success());
        service.ensureGrant(CTX, PEER, BASE, DSP);
    }

    private void approve(String value, Long expiresIn) {
        startPendingGrant();
        var grant = store.find(CTX, PEER).orElseThrow();
        when(client.continueGrant(any(), any(), any())).thenReturn(Result.success(token(value, expiresIn)));
        var hash = GnapGrantService.interactionHash(grant.clientNonce(), "as-nonce", "ref", GATE);
        service.onCallback(grant.callbackId(), Json.createObjectBuilder().add("interact_ref", "ref").add("hash", hash).build());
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

    private static GnapResponse credential(String uri) {
        return new GnapResponse(GnapResponse.Kind.CREDENTIAL, null, uri, null, null, null, null);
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
