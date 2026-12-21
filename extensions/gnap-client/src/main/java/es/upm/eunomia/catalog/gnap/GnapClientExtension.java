package es.upm.eunomia.catalog.gnap;

import es.upm.eunomia.catalog.webhook.ParticipantLifecycleListener;
import org.eclipse.edc.controlplane.iam.AudienceResolver;
import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.protocol.spi.DefaultParticipantIdExtractionFunction;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provider;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.spi.EdcException;
import org.eclipse.edc.spi.iam.IdentityService;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.eclipse.edc.spi.system.ServiceExtensionContext.ANONYMOUS_PARTICIPANT;

/**
 * GNAP client of the catalog, in place of DCP: ds-protocol agents only let in DSP requests bearing a GNAP token they
 * issued.
 * <p>
 * The catalog has the identity of an agent (RSA key and certificate from the vault, its did:jwk in its own Fafnir
 * wallet), gets its participant credential from the authority at start, and runs a grant with each participant the
 * webhook registers. Its {@link IdentityService} hands the crawler the token of each counter-party. The callback the
 * peers post to is served on the webhook context, {@code <webhook path>/gnap/callback/{id}}.
 */
@Extension(GnapClientExtension.NAME)
public class GnapClientExtension implements ServiceExtension {

    public static final String NAME = "GNAP client";
    static final String WEBHOOK_CONTEXT = "webhook";

    @Setting(key = "edc.catalog.gnap.private-key.alias", description = "Vault alias of the PKCS#8 PEM RSA key of the catalog")
    private String privateKeyAlias;

    @Setting(key = "edc.catalog.gnap.certificate.alias", description = "Vault alias of the PEM certificate over that key")
    private String certificateAlias;

    @Setting(key = "edc.catalog.gnap.wallet.url", defaultValue = "http://127.0.0.1:7003",
            description = "API of the catalog's Fafnir wallet")
    private String walletUrl;

    @Setting(key = "edc.catalog.gnap.callback.url", defaultValue = "http://127.0.0.1:8383/webhook/gnap/callback",
            description = "Public URL of the GNAP callback, as the peers reach it")
    private String callbackUrl;

    @Setting(key = "edc.catalog.gnap.class-id", defaultValue = "FederatedCatalog",
            description = "GNAP client class_id, the nick the peers give the catalog")
    private String classId;

    @Setting(key = "edc.catalog.gnap.authority.url", required = false,
            description = "Base URL of the authority (Heimdall) that issues the participant credential; no onboarding if unset")
    private String authorityUrl;

    @Setting(key = "edc.catalog.gnap.authority.vc-configuration", defaultValue = "DataSpaceParticipant_jwt_vc_json",
            description = "Credential configuration asked of the authority")
    private String vcConfiguration;

    @Setting(key = "edc.catalog.gnap.authority.vc-type", defaultValue = "DataSpaceParticipant",
            description = "Credential type that, held by the wallet, makes onboarding unnecessary")
    private String vcType;

    @Setting(key = "edc.catalog.gnap.token.refresh-margin", defaultValue = "60",
            description = "Seconds before expiry at which the access token is rotated")
    private long refreshMarginSeconds;

    @Setting(key = "edc.catalog.gnap.grant.retry", defaultValue = "120",
            description = "Seconds after which an unfinished grant is given up and started again")
    private long retrySeconds;

    @Setting(key = "edc.participant.id", defaultValue = ANONYMOUS_PARTICIPANT,
            description = "Participant id of the catalog; should be the did:jwk of its key")
    private String participantId;

    @Inject
    private Vault vault;
    @Inject
    private EdcHttpClient httpClient;
    @Inject
    private WebService webService;
    @Inject
    private TargetNodeDirectory directory;
    @Inject
    private GnapGrantStore store;
    @Inject
    private Monitor monitor;

    private ExecutorService executor;
    private GnapIdentity identity;
    private FafnirWallet wallet;
    private GnapGrantService grants;
    private Monitor log;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        log = monitor.withPrefix("GNAP");
        identity = GnapIdentity.fromPem(secret(privateKeyAlias), secret(certificateAlias));
        if (!identity.did().equals(participantId)) {
            log.warning("edc.participant.id is %s but the key's did:jwk is %s: peers will know the catalog by the latter"
                    .formatted(participantId, identity.did()));
        }
        executor = Executors.newFixedThreadPool(2, runnable -> {
            var thread = new Thread(runnable, "gnap-client");
            thread.setDaemon(true);
            return thread;
        });
        var client = new GnapClient(httpClient, new HttpSigSigner(identity), classId);
        wallet = new FafnirWallet(httpClient, walletUrl);
        grants = new GnapGrantService(client, wallet, store, new GateDiscovery(httpClient), executor, log, Clock.systemUTC(),
                callbackUrl, Duration.ofSeconds(refreshMarginSeconds), Duration.ofSeconds(retrySeconds));
        webService.registerResource(WEBHOOK_CONTEXT, new GnapCallbackController(grants, log));
        log.info("Client %s (keyid %s), wallet %s, callback %s".formatted(identity.did(), identity.thumbprint(), walletUrl, callbackUrl));
    }

    @Override
    public void start() {
        executor.execute(this::bootstrap);
    }

    @Override
    public void shutdown() {
        executor.shutdownNow();
    }

    /** Wallet identity and authority credential, retried while wallet or authority are not up yet. */
    private void bootstrap() {
        for (int attempt = 1; attempt <= 10 && !Thread.currentThread().isInterrupted(); attempt++) {
            var result = wallet.ensureIdentity(privateKeyAlias, secret(privateKeyAlias), secret(certificateAlias))
                    .compose(did -> did.equals(identity.did()) ? Result.success()
                            : Result.<Void>failure("the wallet's default DID is %s, not the key's %s".formatted(did, identity.did())))
                    .compose(v -> authorityUrl == null ? Result.<Void>success()
                            : grants.onboard(GnapGrantService.defaultGate(authorityUrl), vcConfiguration, vcType));
            if (result.succeeded()) {
                log.info("Wallet identity %s ready%s".formatted(identity.did(), authorityUrl == null ? "" : ", onboarded with " + authorityUrl));
                return;
            }
            log.warning("Bootstrap attempt %d failed: %s".formatted(attempt, result.getFailureDetail()));
            try {
                TimeUnit.SECONDS.sleep(Math.min(30, 3L * attempt));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        log.severe("Bootstrap gave up: the catalog cannot present credentials to the peers");
    }

    private String secret(String alias) {
        var value = vault.resolveSecret(alias);
        if (value == null) {
            throw new EdcException("Secret '%s' is not in the vault (see scripts/fc-identity.sh)".formatted(alias));
        }
        return value;
    }

    @Provider
    public IdentityService identityService() {
        return new GnapIdentityService(grants, directory);
    }

    /** The audience of a request is the counter-party id, the DID of the agent. */
    @Provider
    public AudienceResolver audienceResolver() {
        return message -> Result.success(message.getCounterPartyId());
    }

    /** Required by the DSP API module; the catalog serves no DSP requests, so this is never called with a token. */
    @Provider
    public DefaultParticipantIdExtractionFunction participantIdExtractionFunction() {
        return claimToken -> claimToken.getStringClaim("client_id");
    }

    /** The webhook's directory changes start and drop grants. */
    @Provider
    public ParticipantLifecycleListener participantLifecycleListener() {
        return new ParticipantLifecycleListener() {
            @Override
            public void registered(String participantContextId, String did, String baseUrl, String dspUrl) {
                grants.requestAsync(participantContextId, did, baseUrl, GnapClient.trim(dspUrl));
            }

            @Override
            public void unregistered(String participantContextId, String did) {
                executor.execute(() -> grants.revoke(participantContextId, did));
            }
        };
    }
}
