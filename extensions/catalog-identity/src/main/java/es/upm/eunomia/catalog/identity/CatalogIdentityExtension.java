package es.upm.eunomia.catalog.identity;

import es.upm.eunomia.catalog.common.DaemonThreads;
import es.upm.eunomia.catalog.gnap.GnapClient;
import es.upm.eunomia.catalog.gnap.GnapIdentity;
import es.upm.eunomia.catalog.gnap.httpsig.HttpSigSigner;
import es.upm.eunomia.catalog.spi.CatalogIdentity;
import es.upm.eunomia.catalog.spi.CredentialWallet;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.runtime.metamodel.annotation.Configuration;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provider;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.runtime.metamodel.annotation.Settings;
import org.eclipse.edc.spi.EdcException;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.eclipse.edc.spi.system.ServiceExtensionContext.ANONYMOUS_PARTICIPANT;

/**
 * Gives the catalog the identity of an agent: key and certificate from the vault, a did:jwk in its own Fafnir wallet
 * and the credentials of the authority, requested in the background at start ({@link CatalogOnboarding}).
 */
@Extension(CatalogIdentityExtension.NAME)
public class CatalogIdentityExtension implements ServiceExtension {

    public static final String NAME = "Catalog identity";

    @Configuration
    private IdentityConfiguration configuration;
    @Inject
    private Vault vault;
    @Inject
    private EdcHttpClient httpClient;
    @Inject
    private Monitor monitor;

    private ExecutorService executor;
    private FafnirWallet wallet;
    private GnapClient client;
    private KeyCatalogIdentity identity;
    private CatalogOnboarding onboarding;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        var log = monitor.withPrefix("GNAP");
        var privateKey = secret(configuration.privateKeyAlias());
        var certificate = secret(configuration.certificateAlias());
        var key = GnapIdentity.fromPem(privateKey, certificate);
        if (!key.did().equals(configuration.participantId())) {
            log.warning("edc.participant.id is %s but the key's did:jwk is %s: peers will know the catalog by the latter"
                    .formatted(configuration.participantId(), key.did()));
        }
        client = new GnapClient(httpClient, new HttpSigSigner(key), configuration.displayName());
        wallet = new FafnirWallet(httpClient, configuration.walletUrl());
        onboarding = new CatalogOnboarding(client, wallet, key.did(),
                new CatalogOnboarding.WalletKey(configuration.privateKeyAlias(), privateKey, certificate),
                configuration.authority(), log, Clock.systemUTC());
        identity = new KeyCatalogIdentity(key, onboarding::completed);
        executor = Executors.newSingleThreadExecutor(DaemonThreads.named("catalog-onboarding"));
        log.info("Client %s (keyid %s), wallet %s".formatted(key.did(), key.thumbprint(), configuration.walletUrl()));
    }

    @Override
    public void start() {
        executor.execute(onboarding);
    }

    @Override
    public void shutdown() {
        executor.shutdownNow();
    }

    /** The catalog's DID and whether the authority already issued its credentials. */
    @Provider
    public CatalogIdentity catalogIdentity() {
        return identity;
    }

    /** The wallet that presents those credentials. */
    @Provider
    public CredentialWallet credentialWallet() {
        return wallet;
    }

    /** Signs GNAP requests with the catalog's key. */
    @Provider
    public GnapClient gnapClient() {
        return client;
    }

    private String secret(String alias) {
        var value = vault.resolveSecret(alias);
        if (value == null) {
            throw new EdcException("Secret '%s' is not in the vault (see scripts/fc-identity.sh)".formatted(alias));
        }
        return value;
    }

    @Settings
    record IdentityConfiguration(
            @Setting(key = "edc.catalog.gnap.private-key.alias", description = "Vault alias of the PKCS#8 PEM RSA key of the catalog")
            String privateKeyAlias,
            @Setting(key = "edc.catalog.gnap.certificate.alias", description = "Vault alias of the PEM certificate over that key")
            String certificateAlias,
            @Setting(key = "edc.catalog.gnap.wallet.url", defaultValue = "http://127.0.0.1:7003/api/v1",
                    description = "API of the catalog's Fafnir wallet")
            String walletUrl,
            @Setting(key = "edc.catalog.gnap.callback.url", defaultValue = "http://127.0.0.1:8383/gnap/callback",
                    description = "Public URL of the GNAP callback, as the peers reach it")
            String callbackUrl,
            @Setting(key = "edc.catalog.gnap.display-name", defaultValue = "FederatedCatalog",
                    description = "Required GNAP display name of the catalog")
            String displayName,
            @Setting(key = "edc.catalog.gnap.authority.url", required = false,
                    description = "Base URL of the authority (Heimdall) that issues the participant credential; no onboarding if unset")
            String authorityUrl,
            @Setting(key = "edc.catalog.gnap.authority.vc-configuration", defaultValue = "DataSpaceParticipant_jwt_vc_json",
                    description = "Credential configuration asked of the authority")
            String vcConfiguration,
            @Setting(key = "edc.catalog.gnap.authority.vc-type", defaultValue = "DataSpaceParticipant",
                    description = "Credential type that, held by the wallet, makes onboarding unnecessary")
            String vcType,
            @Setting(key = "edc.participant.id", defaultValue = ANONYMOUS_PARTICIPANT,
                    description = "Participant id of the catalog; should be the did:jwk of its key")
            String participantId
    ) {
        CatalogOnboarding.Authority authority() {
            return new CatalogOnboarding.Authority(authorityUrl, callbackUrl, vcConfiguration, vcType);
        }
    }
}
