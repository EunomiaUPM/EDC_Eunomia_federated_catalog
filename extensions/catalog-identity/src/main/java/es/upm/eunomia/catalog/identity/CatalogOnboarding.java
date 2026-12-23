package es.upm.eunomia.catalog.identity;

import es.upm.eunomia.catalog.common.Urls;
import es.upm.eunomia.catalog.gnap.GateDiscovery;
import es.upm.eunomia.catalog.gnap.GnapClient;
import es.upm.eunomia.catalog.gnap.GnapResponse;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;

import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Joins the dataspace at start: registers the catalog's key in the wallet and asks the authority for the credentials
 * the wallet does not hold yet. Retried for a few minutes, as wallet and authority may still be starting.
 */
class CatalogOnboarding implements Runnable {

    private static final int ATTEMPTS = 10;
    private static final int MAX_WAIT_SECONDS = 30;
    private static final String CATALOG_CONFIGURATION = "DataSpaceCatalog_jwt_vc_json";
    private static final String CATALOG_TYPE = "DataSpaceCatalog";

    private final GnapClient client;
    private final FafnirWallet wallet;
    private final String did;
    private final WalletKey key;
    private final Authority authority;
    private final Monitor monitor;
    private final Clock clock;
    private volatile boolean completed;

    /** What the wallet needs to act as the catalog; {@code id} names the key in it. */
    record WalletKey(String id, String privateKeyPem, String certificatePem) {
    }

    /** Who issues the credentials and which participant credential to ask for; no onboarding when {@code url} is null. */
    record Authority(String url, String callbackUrl, String vcConfiguration, String vcType) {
    }

    CatalogOnboarding(GnapClient client, FafnirWallet wallet, String did, WalletKey key, Authority authority,
                      Monitor monitor, Clock clock) {
        this.client = client;
        this.wallet = wallet;
        this.did = did;
        this.key = key;
        this.authority = authority;
        this.monitor = monitor;
        this.clock = clock;
    }

    /** Whether the wallet holds every credential of the authority; never without an authority. */
    boolean completed() {
        return completed;
    }

    @Override
    public void run() {
        for (int attempt = 1; attempt <= ATTEMPTS && !Thread.currentThread().isInterrupted(); attempt++) {
            var result = ensureWalletIdentity().compose(v -> authority.url() == null ? Result.success() : obtainCredentials());
            if (result.succeeded()) {
                completed = authority.url() != null;
                monitor.info("Wallet identity %s ready%s".formatted(did, completed ? ", onboarded with " + authority.url() : ""));
                return;
            }
            monitor.warning("Bootstrap attempt %d failed: %s".formatted(attempt, result.getFailureDetail()));
            pause(attempt);
        }
        monitor.severe("Bootstrap gave up: the catalog cannot present credentials to the peers");
    }

    private Result<Void> ensureWalletIdentity() {
        return wallet.ensureIdentity(key.id(), key.privateKeyPem(), key.certificatePem())
                .compose(held -> held.equals(did) ? Result.success()
                        : Result.failure("the wallet's default DID is %s, not the key's %s".formatted(held, did)));
    }

    /** The catalog credential goes first: it sets the role in registries that keep the type a participant first had. */
    Result<Void> obtainCredentials() {
        return obtain(CATALOG_CONFIGURATION, CATALOG_TYPE)
                .compose(v -> obtain(authority.vcConfiguration(), authority.vcType()));
    }

    /**
     * Makes sure the wallet holds a valid {@code vcType} credential, asking the authority for one with the
     * certificate as the only proof ({@code method: cert}) when it does not.
     */
    Result<Void> obtain(String vcConfiguration, String vcType) {
        var held = wallet.holdsCredential(vcType, clock.instant());
        if (held.failed()) {
            return held.mapFailure();
        }
        if (held.getContent()) {
            monitor.info("Onboarding: the wallet already holds a %s credential".formatted(vcType));
            return Result.success();
        }
        return request(vcConfiguration).compose(offer -> redeem(offer, vcType));
    }

    /** The credential offer the authority answers with. */
    private Result<String> request(String vcConfiguration) {
        var callback = Urls.trimSlash(authority.callbackUrl()) + "/onboarding-" + UUID.randomUUID();
        var response = client.requestCredential(gate(), vcConfiguration, callback, UUID.randomUUID().toString());
        if (response.failed()) {
            return Result.failure("Credential request refused: " + response.getFailureDetail());
        }
        var answer = response.getContent();
        return answer.kind() == GnapResponse.Kind.CREDENTIAL ? Result.success(answer.credentialUri())
                : Result.failure(("The authority did not issue at once (answered %s); certificate-only requests need "
                + "is_cert_allowed and auto_approve_cert in its config").formatted(answer.kind()));
    }

    private Result<Void> redeem(String offer, String vcType) {
        var received = wallet.receiveCredential(offer);
        if (received.failed()) {
            return Result.failure("The wallet did not take the credential: " + received.getFailureDetail());
        }
        monitor.info("Onboarding: %s credential issued by %s and stored in the wallet".formatted(vcType, gate()));
        return Result.success();
    }

    private String gate() {
        return GateDiscovery.defaultGate(authority.url());
    }

    private static void pause(int attempt) {
        try {
            TimeUnit.SECONDS.sleep(Math.min(MAX_WAIT_SECONDS, 3L * attempt));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
