package es.upm.eunomia.catalog.registry;

import es.upm.eunomia.catalog.common.Urls;
import es.upm.eunomia.catalog.spi.CrawlAccess;
import es.upm.eunomia.catalog.spi.FederatedCatalogView;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import org.eclipse.edc.connector.controlplane.catalog.spi.Catalog;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import static es.upm.eunomia.catalog.common.JsonText.addIfPresent;

/**
 * The federated catalog as consumers read it (G3) and the console shows it: one entry per active enrollment, with
 * the catalog the crawler last cached from its DSP endpoint. A catalog cached before a withdrawal or from an earlier
 * endpoint is never served: only the originator of a current enrollment counts. Nor is one whose agent refused or
 * revoked the crawl grant (G2): the enrollment stays, shown without access.
 */
public class FederatedCatalogReader implements FederatedCatalogView {

    /** Property the crawler stamps on each cached catalog: the DSP URL it was fetched from. */
    static final String ORIGINATOR = "https://w3id.org/edc/v0.0.1/ns/originator";

    private final Publisher publisher;
    private final EnrollmentService enrollments;
    private final CrawlAccess crawlAccess;
    private final Supplier<Collection<Catalog>> cache;
    private final Function<Catalog, Result<JsonObject>> toJson;
    private final Monitor monitor;

    /** Whose catalog this is: its participant context, its DID and the name to show. */
    public record Publisher(String participantContextId, String did, String name) {
    }

    /** {@code cache}: every catalog the crawler has cached; {@code toJson}: how one is serialised. */
    public FederatedCatalogReader(Publisher publisher, EnrollmentService enrollments, CrawlAccess crawlAccess,
                                  Supplier<Collection<Catalog>> cache, Function<Catalog, Result<JsonObject>> toJson, Monitor monitor) {
        this.publisher = publisher;
        this.enrollments = enrollments;
        this.crawlAccess = crawlAccess;
        this.cache = cache;
        this.toJson = toJson;
        this.monitor = monitor;
    }

    @Override
    public JsonObject catalog() {
        var cached = cachedByEndpoint();
        var participants = Json.createArrayBuilder();
        enrollments.all(publisher.participantContextId()).stream()
                .filter(Enrollment::current)
                .sorted(Comparator.comparing(e -> String.valueOf(e.consent().displayName()), String.CASE_INSENSITIVE_ORDER))
                .forEach(e -> participants.add(entry(e, cached.get(Urls.trimSlash(e.dspUrl())))));
        return Json.createObjectBuilder()
                .add("catalog", Json.createObjectBuilder().add("id", publisher.did()).add("name", publisher.name()))
                .add("participants", participants)
                .build();
    }

    @Override
    public JsonObject enrollments() {
        var items = Json.createArrayBuilder();
        enrollments.all(publisher.participantContextId()).forEach(e -> items.add(operatorEntry(e)));
        return Json.createObjectBuilder().add("enrollments", items).build();
    }

    private Map<String, Catalog> cachedByEndpoint() {
        var byEndpoint = new HashMap<String, Catalog>();
        for (var catalog : cache.get()) {
            if (catalog.getProperty(ORIGINATOR) instanceof String originator) {
                byEndpoint.put(Urls.trimSlash(originator), catalog);
            }
        }
        return byEndpoint;
    }

    /** An agent as consumers see it, with the catalog cached from it unless it does not let the crawler in. */
    private JsonObjectBuilder entry(Enrollment enrollment, Catalog catalog) {
        var access = crawlAccess.status(enrollment.participantContextId(), enrollment.did()).orElse(null);
        var denied = access == null || access.state() == CrawlAccess.State.FAILED;
        var last = enrollment.lastCrawl();
        var crawl = Json.createObjectBuilder()
                .add("state", denied ? "no_access" : last.error() != null ? "failed" : last.at() != null ? "ok" : "pending");
        addIfPresent(crawl, "error", denied && access != null ? access.error() : last.error());
        addIfPresent(crawl, "crawled_at", last.at());

        var entry = participant(enrollment).add("crawl", crawl);
        if (catalog != null && !denied) {
            toJson.apply(catalog)
                    .onSuccess(json -> entry.add("catalog", json))
                    .onFailure(f -> monitor.warning("Catalog of %s not serialised: %s".formatted(enrollment.did(), f.getFailureDetail())));
        }
        return entry;
    }

    /** An enrollment as the operator sees it, with the crawl grant behind it. */
    private JsonObjectBuilder operatorEntry(Enrollment enrollment) {
        var entry = participant(enrollment).add("state", enrollment.state().name().toLowerCase());
        addIfPresent(entry, "reason", enrollment.reason());
        addIfPresent(entry, "expires_at", enrollment.consent().expiresAt());
        crawlAccess.status(enrollment.participantContextId(), enrollment.did()).ifPresent(status -> {
            var access = Json.createObjectBuilder().add("state", status.state().name().toLowerCase());
            addIfPresent(access, "error", status.error());
            addIfPresent(access, "updated_at", status.updatedAt());
            addIfPresent(access, "expires_at", status.accessExpiresAt());
            entry.add("crawl_access", access);
        });
        return entry;
    }

    private static JsonObjectBuilder participant(Enrollment enrollment) {
        var participant = Json.createObjectBuilder().add("participant_id", enrollment.did());
        addIfPresent(participant, "name", enrollment.consent().displayName());
        addIfPresent(participant, "dsp_url", enrollment.dspUrl());
        addIfPresent(participant, "enrolled_at", enrollment.enrolledAt());
        return participant;
    }
}
