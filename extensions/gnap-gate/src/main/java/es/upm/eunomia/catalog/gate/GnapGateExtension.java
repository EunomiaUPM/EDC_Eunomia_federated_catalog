package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.DaemonThreads;
import es.upm.eunomia.catalog.gate.api.DidDocumentController;
import es.upm.eunomia.catalog.gate.api.FederatedCatalogController;
import es.upm.eunomia.catalog.gate.api.GateController;
import es.upm.eunomia.catalog.gate.api.GateExceptionMapper;
import es.upm.eunomia.catalog.gate.api.VerifierController;
import es.upm.eunomia.catalog.gate.oid4vp.DidResolver;
import es.upm.eunomia.catalog.gate.oid4vp.PresentationVerifier;
import es.upm.eunomia.catalog.gate.oid4vp.StatusListChecker;
import es.upm.eunomia.catalog.gate.oid4vp.TrustedIssuers;
import es.upm.eunomia.catalog.gnap.httpsig.HttpSigVerifier;
import es.upm.eunomia.catalog.spi.CatalogIdentity;
import es.upm.eunomia.catalog.spi.EnrollmentLifecycle;
import es.upm.eunomia.catalog.spi.FederatedCatalogView;
import es.upm.eunomia.catalog.spi.GateGrantsView;
import es.upm.eunomia.catalog.spi.PublicContext;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.runtime.metamodel.annotation.Configuration;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provider;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.runtime.metamodel.annotation.Settings;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.transaction.spi.TransactionContext;
import org.eclipse.edc.web.spi.WebService;

import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.eclipse.edc.spi.system.ServiceExtensionContext.ANONYMOUS_PARTICIPANT;

/**
 * The door of the catalog: agents enroll themselves (G1) and consumers read what it crawled (G3), both with a GNAP
 * grant that takes a credential of the dataspace. Everything is served on the public context.
 */
@Extension(GnapGateExtension.NAME)
public class GnapGateExtension implements ServiceExtension {

    public static final String NAME = "GNAP gate";
    /** One for the periodic check, one for agents just enrolled. */
    private static final int THREADS = 2;

    @Configuration
    private GateConfiguration configuration;
    @Inject
    private GateGrantStore store;
    @Inject
    private EnrollmentLifecycle enrollments;
    @Inject
    private FederatedCatalogView federatedCatalog;
    @Inject
    private CatalogIdentity identity;
    @Inject
    private EdcHttpClient httpClient;
    @Inject
    private TransactionContext transactions;
    @Inject
    private WebService webService;
    @Inject
    private Monitor monitor;

    private ScheduledExecutorService scheduler;
    private GateServices gate;
    private Monitor log;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        log = monitor.withPrefix("Gate");
        scheduler = Executors.newScheduledThreadPool(THREADS, DaemonThreads.named("gnap-gate"));
        var clock = Clock.systemUTC();
        var endpoints = new GateEndpoints(configuration.publicUrl());
        var dids = new DidResolver(httpClient);
        var statusLists = new StatusListChecker(httpClient, dids, clock);
        var issuers = new TrustedIssuers(configuration.issuers(), configuration.authorityUrl(), httpClient, log);
        var presentations = new PresentationVerifier(dids, statusLists, issuers, clock);
        gate = GateServices.compose(new GateServices.Dependencies(store, enrollments, identity, new HttpSigVerifier(clock),
                presentations, statusLists, httpClient, transactions, scheduler, log, clock), endpoints, configuration.gateSettings());

        Stream.of(new GateController(gate.requests(), gate.continuations(), gate.tokens()),
                        new VerifierController(gate.presentations()),
                        new FederatedCatalogController(gate.readAccess(), federatedCatalog, endpoints),
                        new DidDocumentController(identity, endpoints),
                        new GateExceptionMapper())
                .forEach(resource -> webService.registerResource(PublicContext.NAME, resource));
        log.info("%s, federated read %s, credentials %s".formatted(endpoints.grant(), endpoints.federatedCatalog(), configuration.credentialTypes()));
    }

    @Override
    public void start() {
        scheduler.scheduleWithFixedDelay(this::revalidate, configuration.revalidatePeriod(), configuration.revalidatePeriod(), TimeUnit.SECONDS);
    }

    @Override
    public void shutdown() {
        scheduler.shutdownNow();
    }

    /** What the console shows of the grants. */
    @Provider
    public GateGrantsView gateGrantsView() {
        return new GateGrantsReader(store, configuration.contextId());
    }

    /** Never throws: the scheduler would not call it again. */
    private void revalidate() {
        try {
            gate.revalidation().revalidate();
        } catch (RuntimeException e) {
            log.warning("revalidation failed: " + e.getMessage());
        }
    }

    @Settings
    record GateConfiguration(
            @Setting(key = "edc.catalog.registry.public.url", defaultValue = "http://127.0.0.1:8383",
                    description = "Public base of the GNAP context as the agents reach it; the gate checks signatures against it")
            String publicUrl,
            @Setting(key = "edc.catalog.registry.https.required", defaultValue = "true",
                    description = "Refuse http finish URIs, agent origins and DSP endpoints")
            boolean httpsRequired,
            @Setting(key = "edc.catalog.registry.credential.types", defaultValue = "DataSpaceParticipant",
                    description = "Comma-separated credential types an agent presents to enroll or read")
            String credentialTypes,
            @Setting(key = "edc.catalog.registry.trusted-issuers", required = false,
                    description = "Comma-separated DIDs whose credentials are accepted; defaults to the authority's DID")
            String trustedIssuers,
            @Setting(key = "edc.catalog.gnap.authority.url", required = false,
                    description = "Authority whose DID is trusted when edc.catalog.registry.trusted-issuers is unset")
            String authorityUrl,
            @Setting(key = "edc.catalog.registry.holder-binding", defaultValue = "true",
                    description = "The presentation must be signed with the key that signed the grant request")
            boolean holderBinding,
            @Setting(key = "edc.catalog.registry.access.lifetime", defaultValue = "3600",
                    description = "Seconds an access token lives before it is rotated")
            long accessLifetime,
            @Setting(key = "edc.catalog.registry.enrollment.lifetime", defaultValue = "7776000",
                    description = "Seconds an enrollment lasts at most (also bound by the credential's expiry)")
            long enrollmentLifetime,
            @Setting(key = "edc.catalog.registry.read.lifetime", defaultValue = "86400",
                    description = "Seconds a read grant lasts at most (also bound by the credential's expiry)")
            long readLifetime,
            @Setting(key = "edc.catalog.registry.status.grace", defaultValue = "86400",
                    description = "Seconds a grant survives while its credential's status list cannot be checked")
            long statusGrace,
            @Setting(key = "edc.catalog.registry.revalidate.period", defaultValue = "300",
                    description = "Seconds between revalidations of the credentials behind the grants")
            long revalidatePeriod,
            @Setting(key = "edc.participant.id", defaultValue = ANONYMOUS_PARTICIPANT, description = "Participant id of the catalog")
            String participantId,
            @Setting(key = "edc.participant.context.id", required = false,
                    description = "Participant context of the directory and the cache; defaults to edc.participant.id")
            String participantContextId
    ) {
        String contextId() {
            return participantContextId != null ? participantContextId : participantId;
        }

        Set<String> issuers() {
            return trustedIssuers == null ? Set.of() : Set.copyOf(list(trustedIssuers));
        }

        GateSettings gateSettings() {
            return new GateSettings(contextId(), list(credentialTypes), httpsRequired, holderBinding, Duration.ofSeconds(accessLifetime),
                    Duration.ofSeconds(enrollmentLifetime), Duration.ofSeconds(readLifetime), Duration.ofSeconds(statusGrace));
        }

        private static List<String> list(String commaSeparated) {
            return Arrays.stream(commaSeparated.split(",")).map(String::strip).filter(item -> !item.isEmpty()).toList();
        }
    }
}
