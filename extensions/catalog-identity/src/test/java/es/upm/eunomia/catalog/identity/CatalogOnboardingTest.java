package es.upm.eunomia.catalog.identity;

import es.upm.eunomia.catalog.gnap.GnapClient;
import es.upm.eunomia.catalog.gnap.GnapResponse;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.Test;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CatalogOnboardingTest {

    private static final String DID = "did:jwk:catalog";
    private static final String GATE = "http://heimdall/api/v1/gate/access";

    private final GnapClient client = mock(GnapClient.class);
    private final FafnirWallet wallet = mock(FafnirWallet.class);
    private final CatalogOnboarding onboarding = onboarding("http://heimdall/");

    @Test
    void isCompleteOnceTheWalletHoldsEveryCredential() {
        when(wallet.ensureIdentity("key", "pem", "cert")).thenReturn(Result.success(DID));
        when(wallet.holdsCredential(any(), any())).thenReturn(Result.success(true));
        assertThat(onboarding.completed()).isFalse();

        onboarding.run();

        assertThat(onboarding.completed()).isTrue();
    }

    @Test
    void withoutAnAuthorityOnlyTheWalletIsSetUp() {
        when(wallet.ensureIdentity("key", "pem", "cert")).thenReturn(Result.success(DID));
        var alone = onboarding(null);

        alone.run();

        assertThat(alone.completed()).isFalse();
        verify(wallet, never()).holdsCredential(any(), any());
    }

    @Test
    void establishesTheCatalogRoleBeforeRegisteringMembership() {
        when(wallet.holdsCredential(anyString(), any())).thenReturn(Result.success(false));
        when(client.requestCredential(eq(GATE), eq("DataSpaceCatalog_jwt_vc_json"), anyString(), anyString()))
                .thenReturn(Result.success(credential("offer://catalog")));
        when(client.requestCredential(eq(GATE), eq("DataSpaceParticipant_jwt_vc_json"), anyString(), anyString()))
                .thenReturn(Result.success(credential("offer://member")));
        when(wallet.receiveCredential(anyString())).thenReturn(Result.success());

        var result = onboarding.obtainCredentials();

        assertThat(result.succeeded()).isTrue();
        var order = inOrder(wallet);
        order.verify(wallet).receiveCredential("offer://catalog");
        order.verify(wallet).receiveCredential("offer://member");
    }

    @Test
    void skipsIssuanceWhenBothCredentialsArePresent() {
        when(wallet.holdsCredential(eq("DataSpaceParticipant"), any())).thenReturn(Result.success(true));
        when(wallet.holdsCredential(eq("DataSpaceCatalog"), any())).thenReturn(Result.success(true));
        assertThat(onboarding.obtainCredentials().succeeded()).isTrue();
        verify(wallet).holdsCredential(eq("DataSpaceCatalog"), any());
        verify(client, never()).requestCredential(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void onboardingRedeemsTheOfferedCredential() {
        when(wallet.holdsCredential(eq("DataSpaceParticipant"), any())).thenReturn(Result.success(false));
        when(client.requestCredential(eq(GATE), eq("DataSpaceParticipant_jwt_vc_json"), anyString(), anyString()))
                .thenReturn(Result.success(credential("offer://1")));
        when(wallet.receiveCredential("offer://1")).thenReturn(Result.success());

        assertThat(onboarding.obtain("DataSpaceParticipant_jwt_vc_json", "DataSpaceParticipant").succeeded()).isTrue();
        verify(wallet).receiveCredential("offer://1");
    }

    @Test
    void onboardingIsSkippedWhenTheWalletHoldsTheCredential() {
        when(wallet.holdsCredential(eq("DataSpaceParticipant"), any())).thenReturn(Result.success(true));

        assertThat(onboarding.obtain("X", "DataSpaceParticipant").succeeded()).isTrue();
        verify(client, never()).requestCredential(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void onboardingFailsWhenTheAuthorityDoesNotIssueAtOnce() {
        when(wallet.holdsCredential(any(), any())).thenReturn(Result.success(false));
        when(client.requestCredential(anyString(), anyString(), anyString(), anyString())).thenReturn(Result.success(pending("openid4vp://x")));

        assertThat(onboarding.obtain("X", "Y").getFailureDetail()).contains("auto_approve_cert");
        verify(wallet, never()).receiveCredential(any());
    }

    private CatalogOnboarding onboarding(String authority) {
        return new CatalogOnboarding(client, wallet, DID, new CatalogOnboarding.WalletKey("key", "pem", "cert"),
                new CatalogOnboarding.Authority(authority, "http://127.0.0.1:8383/gnap/callback/",
                        "DataSpaceParticipant_jwt_vc_json", "DataSpaceParticipant"), mock(Monitor.class), Clock.systemUTC());
    }

    private static GnapResponse credential(String uri) {
        return new GnapResponse(GnapResponse.Kind.CREDENTIAL, null, uri, null, null, null, null);
    }

    private static GnapResponse pending(String oid4vp) {
        return new GnapResponse(GnapResponse.Kind.PENDING, null, null, new GnapResponse.Continuation("http://peer/continue", "cont", null),
                oid4vp, "as-nonce", null);
    }
}
