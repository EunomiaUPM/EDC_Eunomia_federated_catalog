package es.upm.eunomia.catalog.registry;

import es.upm.eunomia.catalog.common.DaemonThreads;
import es.upm.eunomia.catalog.registry.api.RegistryAdminController;
import es.upm.eunomia.catalog.spi.CatalogIdentity;
import es.upm.eunomia.catalog.spi.CrawlAccess;
import es.upm.eunomia.catalog.spi.EnrollmentLifecycle;
import es.upm.eunomia.catalog.spi.FederatedCatalogView;
import jakarta.json.JsonObject;
import org.eclipse.edc.catalog.spi.QueryService;
import org.eclipse.edc.connector.controlplane.catalog.spi.Catalog;
import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.crawler.spi.event.TargetNodeCrawled;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.jsonld.spi.JsonLd;
import org.eclipse.edc.runtime.metamodel.annotation.Configuration;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provider;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.runtime.metamodel.annotation.Settings;
import org.eclipse.edc.spi.event.EventRouter;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.transform.spi.TypeTransformerRegistry;
import org.eclipse.edc.web.spi.WebService;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.eclipse.edc.spi.system.ServiceExtensionContext.ANONYMOUS_PARTICIPANT;

/**
 * Keeps the agents that enrolled, points EDC's crawler at them and publishes what it brings back. The gate drives it
 * through {@link EnrollmentLifecycle}; the operator, through the Management API.
 */
@Extension(ParticipantRegistryExtension.NAME)
public class ParticipantRegistryExtension implements ServiceExtension {

    public static final String NAME = "Participant registry";
    private static final String DSP_VERSION = "2025-1";
    private static final String DSP_PROFILE = "dataspace-protocol-http:2025-1";
    private static final String MANAGEMENT_CONTEXT = "management";
    private static final String MANAGEMENT_TRANSFORMERS = "management-api";
    private static final String FEDERATED_CATALOG_SCOPE = "FEDERATED_CATALOG_API:v4";
    private static final long FIRST_RECONCILIATION_SECONDS = 5;
    /** One cached catalog per enrolled agent; far above any expected federation. */
    private static final QuerySpec CACHE_QUERY = QuerySpec.Builder.newInstance().limit(10_000).build();

    @Configuration
    private RegistryConfiguration configuration;
    @Inject
    private EnrollmentStore store;
    @Inject
    private CrawlAccess crawlAccess;
    @Inject
    private CatalogIdentity identity;
    @Inject
    private TargetNodeDirectory directory;
    @Inject
    private QueryService queryService;
    @Inject
    private EdcHttpClient httpClient;
    @Inject
    private TypeTransformerRegistry transformers;
    @Inject
    private JsonLd jsonLd;
    @Inject
    private EventRouter eventRouter;
    @Inject
    private WebService webService;
    @Inject
    private Monitor monitor;

    private ScheduledExecutorService scheduler;
    private EnrollmentService enrollments;
    private EnrollmentReconciler reconciler;
    private FederatedCatalogReader reader;
    private Monitor log;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        log = monitor.withPrefix("Registry");
        var clock = Clock.systemUTC();
        var contextId = configuration.contextId();
        var targets = new CrawlTargets(directory, crawlAccess, log, DSP_PROFILE);
        enrollments = new EnrollmentService(store, targets, new DspEndpointResolver(httpClient, DSP_VERSION)::resolve, log,
                clock, configuration.httpsRequired());
        reconciler = new EnrollmentReconciler(enrollments, store, targets, log, clock);
        reader = new FederatedCatalogReader(new FederatedCatalogReader.Publisher(contextId, identity.did(), configuration.catalogName()),
                enrollments, crawlAccess, this::cachedCatalogs, this::toJson, log);
        scheduler = Executors.newSingleThreadScheduledExecutor(DaemonThreads.named("participant-registry"));

        webService.registerResource(MANAGEMENT_CONTEXT, new RegistryAdminController(reader, enrollments, contextId));
        eventRouter.registerSync(TargetNodeCrawled.class, new CrawlRecorder(enrollments, contextId, log));
    }

    @Override
    public void start() {
        scheduler.scheduleWithFixedDelay(this::reconcile, FIRST_RECONCILIATION_SECONDS, configuration.reconcilePeriod(), TimeUnit.SECONDS);
    }

    @Override
    public void shutdown() {
        scheduler.shutdownNow();
    }

    /** Where the gate records, moves and withdraws consents. */
    @Provider
    public EnrollmentLifecycle enrollmentLifecycle() {
        return enrollments;
    }

    /** What consumers read and the console shows. */
    @Provider
    public FederatedCatalogView federatedCatalogView() {
        return reader;
    }

    /** Never throws: the scheduler would not call it again. */
    private void reconcile() {
        try {
            reconciler.reconcile(configuration.contextId());
        } catch (RuntimeException e) {
            log.warning("reconciliation failed: " + e.getMessage());
        }
    }

    private Collection<Catalog> cachedCatalogs() {
        return queryService.getCatalog(configuration.contextId(), CACHE_QUERY).orElse(f -> List.of());
    }

    /** As the Management API of the Federated Catalog serialises it. */
    private Result<JsonObject> toJson(Catalog catalog) {
        return transformers.forContext(MANAGEMENT_TRANSFORMERS).transform(catalog, JsonObject.class)
                .compose(json -> jsonLd.compact(json, FEDERATED_CATALOG_SCOPE));
    }

    @Settings
    record RegistryConfiguration(
            @Setting(key = "edc.catalog.registry.https.required", defaultValue = "true",
                    description = "Refuse http finish URIs, agent origins and DSP endpoints")
            boolean httpsRequired,
            @Setting(key = "edc.catalog.registry.reconcile.period", defaultValue = "30",
                    description = "Seconds between reconciliations of enrollments, directory and crawl grants")
            long reconcilePeriod,
            @Setting(key = "edc.catalog.registry.name", defaultValue = "Federated Catalog",
                    description = "Name of the catalog in the federated read")
            String catalogName,
            @Setting(key = "edc.participant.id", defaultValue = ANONYMOUS_PARTICIPANT, description = "Participant id of the catalog")
            String participantId,
            @Setting(key = "edc.participant.context.id", required = false,
                    description = "Participant context of the directory and the cache; defaults to edc.participant.id")
            String participantContextId
    ) {
        String contextId() {
            return participantContextId != null ? participantContextId : participantId;
        }
    }
}
