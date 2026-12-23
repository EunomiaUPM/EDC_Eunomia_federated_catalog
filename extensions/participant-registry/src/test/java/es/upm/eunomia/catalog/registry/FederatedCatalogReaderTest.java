package es.upm.eunomia.catalog.registry;

import es.upm.eunomia.catalog.spi.Consent;
import es.upm.eunomia.catalog.spi.CrawlAccess;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import org.eclipse.edc.connector.controlplane.catalog.spi.Catalog;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FederatedCatalogReaderTest {

    private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");

    private static final FederatedCatalogReader.Publisher PUBLISHER =
            new FederatedCatalogReader.Publisher("ctx", "did:jwk:catalog", "Federated Catalog");

    private final EnrollmentService enrollments = mock(EnrollmentService.class);
    private final CrawlAccess crawlAccess = mock(CrawlAccess.class);

    @BeforeEach
    void everyCrawlGrantApproved() {
        when(crawlAccess.status(eq("ctx"), anyString()))
                .thenReturn(Optional.of(new CrawlAccess.Status(CrawlAccess.State.APPROVED, null, NOW, NOW.plusSeconds(3600))));
    }

    @Test
    void servesOnlyTheCatalogsOfCurrentEnrollmentsFromTheirEndpoint() {
        when(enrollments.all("ctx")).thenReturn(List.of(
                enrollment("did:web:a", Enrollment.State.ACTIVE, "https://a.example/dsp", NOW, null),
                enrollment("did:web:b", Enrollment.State.WITHDRAWN, "https://b.example/dsp", NOW, null),
                enrollment("did:web:c", Enrollment.State.ACTIVE, "https://c.example/dsp", null, "401 Unauthorized")));
        var reader = new FederatedCatalogReader(PUBLISHER, enrollments, crawlAccess, () -> List.of(
                catalog("a-now", "https://a.example/dsp/"),
                catalog("b-before-withdrawal", "https://b.example/dsp"),
                catalog("c-old-endpoint", "https://c-old.example/dsp")),
                c -> Result.success(Json.createObjectBuilder().add("@id", c.getId()).build()), mock(Monitor.class));

        var read = reader.catalog();

        var participants = read.getJsonArray("participants").getValuesAs(JsonObject.class);
        assertThat(participants).extracting(p -> p.getString("participant_id")).containsExactly("did:web:a", "did:web:c");
        assertThat(participants.get(0).getJsonObject("catalog").getString("@id")).isEqualTo("a-now");
        assertThat(participants.get(0).getJsonObject("crawl").getString("state")).isEqualTo("ok");
        assertThat(participants.get(1).containsKey("catalog")).isFalse();
        assertThat(participants.get(1).getJsonObject("crawl").getString("state")).isEqualTo("failed");
        assertThat(read.getJsonObject("catalog").getString("id")).isEqualTo("did:jwk:catalog");
    }

    @Test
    void hidesTheCatalogOfAnAgentThatRefusedTheCrawlGrant() {
        when(enrollments.all("ctx")).thenReturn(List.of(enrollment("did:web:a", Enrollment.State.ACTIVE, "https://a.example/dsp", NOW, null)));
        when(crawlAccess.status("ctx", "did:web:a"))
                .thenReturn(Optional.of(new CrawlAccess.Status(CrawlAccess.State.FAILED, "the grant was rejected", NOW, null)));
        var reader = new FederatedCatalogReader(PUBLISHER, enrollments, crawlAccess,
                () -> List.of(catalog("a-before-revocation", "https://a.example/dsp")),
                c -> Result.success(Json.createObjectBuilder().add("@id", c.getId()).build()), mock(Monitor.class));

        var participant = reader.catalog().getJsonArray("participants").getJsonObject(0);

        assertThat(participant.containsKey("catalog")).isFalse();
        assertThat(participant.getJsonObject("crawl").getString("state")).isEqualTo("no_access");
        assertThat(participant.getJsonObject("crawl").getString("error")).isEqualTo("the grant was rejected");
    }

    @Test
    void theOperatorSeesEveryEnrollmentWithItsCrawlGrant() {
        when(enrollments.all("ctx")).thenReturn(List.of(enrollment("did:web:b", Enrollment.State.WITHDRAWN, "https://b.example/dsp", NOW, null)));
        var reader = new FederatedCatalogReader(PUBLISHER, enrollments, crawlAccess, List::of, c -> Result.failure("unused"), mock(Monitor.class));

        assertThat(reader.enrollments()).hasToString("""
                {"enrollments":[{"participant_id":"did:web:b","name":"b","dsp_url":"https://b.example/dsp",\
                "enrolled_at":"2026-12-23T10:00:00Z","state":"withdrawn","expires_at":"2026-12-23T11:00:00Z",\
                "crawl_access":{"state":"approved","updated_at":"2026-12-23T10:00:00Z","expires_at":"2026-12-23T11:00:00Z"}}]}""");
    }

    private static Enrollment enrollment(String did, Enrollment.State state, String dspUrl, Instant crawledAt, String crawlError) {
        var consent = new Consent("ctx", did, did.substring(8), "https://" + did.substring(8) + ".example", "grant-" + did, NOW.plusSeconds(3600));
        return new Enrollment(consent, state, dspUrl, null, NOW, new Enrollment.LastCrawl(crawledAt, crawlError), NOW, 0);
    }

    private static Catalog catalog(String id, String originator) {
        return Catalog.Builder.newInstance().id(id).property(FederatedCatalogReader.ORIGINATOR, originator).build();
    }
}
