package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.common.DaemonThreads;
import es.upm.eunomia.catalog.gnap.GateDiscovery;
import es.upm.eunomia.catalog.gnap.GnapClient;
import es.upm.eunomia.catalog.spi.CrawlAccess;
import es.upm.eunomia.catalog.spi.CredentialWallet;
import es.upm.eunomia.catalog.spi.PublicContext;
import org.eclipse.edc.controlplane.iam.AudienceResolver;
import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.protocol.spi.DefaultParticipantIdExtractionFunction;
import org.eclipse.edc.runtime.metamodel.annotation.Configuration;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provider;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.runtime.metamodel.annotation.Settings;
import org.eclipse.edc.spi.iam.IdentityService;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lets EDC's crawler into ds-protocol agents, which only admit DSP requests bearing a GNAP token they issued. Provides
 * {@link CrawlAccess} to the participant registry and, in place of DCP, the {@link IdentityService} of the DSP client.
 */
@Extension(CrawlAccessExtension.NAME)
public class CrawlAccessExtension implements ServiceExtension {

    public static final String NAME = "Crawl access";
    private static final int THREADS = 2;

    @Configuration
    private CrawlAccessConfiguration configuration;
    @Inject
    private GnapClient client;
    @Inject
    private CredentialWallet wallet;
    @Inject
    private CrawlGrantStore store;
    @Inject
    private TargetNodeDirectory directory;
    @Inject
    private EdcHttpClient httpClient;
    @Inject
    private WebService webService;
    @Inject
    private Monitor monitor;

    private ExecutorService executor;
    private CrawlGrantService grants;
    private CrawlTokenSource tokens;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        var log = monitor.withPrefix("GNAP");
        var clock = Clock.systemUTC();
        executor = Executors.newFixedThreadPool(THREADS, DaemonThreads.named("crawl-access"));
        var requester = new CrawlGrantRequester(client, new GateDiscovery(httpClient), wallet, store, log, clock,
                configuration.callbackUrl(), Duration.ofSeconds(configuration.retrySeconds()));
        grants = new CrawlGrantService(requester, client, store, executor, log, clock);
        tokens = new CrawlTokenSource(client, store, target -> grants.request(target, null), log, clock,
                Duration.ofSeconds(configuration.refreshMarginSeconds()));
        webService.registerResource(PublicContext.NAME,
                new CrawlCallbackController(new CrawlGrantCallback(client, store, log, clock), log));
        log.info("Crawl grants called back at " + configuration.callbackUrl());
    }

    @Override
    public void shutdown() {
        executor.shutdownNow();
    }

    /** Grants with the enrolled agents, started and dropped by the participant registry. */
    @Provider
    public CrawlAccess crawlAccess() {
        return grants;
    }

    /** The GNAP token of each counter-party, for EDC's DSP client. */
    @Provider
    public IdentityService identityService() {
        return new CrawlIdentityService(tokens, directory);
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

    @Settings
    record CrawlAccessConfiguration(
            @Setting(key = "edc.catalog.gnap.callback.url", defaultValue = "http://127.0.0.1:8383/gnap/callback",
                    description = "Public URL of the GNAP callback, as the peers reach it")
            String callbackUrl,
            @Setting(key = "edc.catalog.gnap.token.refresh-margin", defaultValue = "60",
                    description = "Seconds before expiry at which the access token is rotated")
            long refreshMarginSeconds,
            @Setting(key = "edc.catalog.gnap.grant.retry", defaultValue = "120",
                    description = "Seconds after which an unfinished grant is given up and started again")
            long retrySeconds
    ) {
    }
}
