package es.upm.eunomia.catalog.registry;

import es.upm.eunomia.catalog.registry.store.InMemoryEnrollmentStore;
import es.upm.eunomia.catalog.spi.Consent;
import es.upm.eunomia.catalog.spi.CrawlAccess;
import org.eclipse.edc.crawler.spi.TargetNode;
import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class EnrollmentServiceTest {

    private static final String CTX = "did:jwk:catalog";
    private static final String DID = "did:jwk:provider";
    private static final String ORIGIN = "https://provider.example";
    private static final String DSP = ORIGIN + "/dsp/current";
    private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");

    private final InMemoryEnrollmentStore store = new InMemoryEnrollmentStore();
    private final FakeDirectory directory = new FakeDirectory();
    private final FakeCrawlAccess crawl = new FakeCrawlAccess();
    private Result<String> resolution = Result.success(DSP);
    private Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private final Monitor monitor = new Monitor() {
    };

    private EnrollmentService service() {
        return new EnrollmentService(store, targets(), origin -> resolution, monitor, clock, true);
    }

    private CrawlTargets targets() {
        return new CrawlTargets(directory, crawl, monitor, "dataspace-protocol-http:2025-1");
    }

    private void reconcile() {
        new EnrollmentReconciler(service(), store, targets(), monitor, clock).reconcile(CTX);
    }

    /** What the gate does with an approved enrollment grant. */
    private Result<Enrollment> enroll(String origin, String grantId, Instant expiresAt) {
        return service().record(new Consent(CTX, DID, "Provider", origin, grantId, expiresAt)).map(v -> {
            service().activate(CTX, DID);
            return store.find(CTX, DID).orElseThrow();
        });
    }

    private Result<Void> withdraw(String reason) {
        return service().withdraw(store.find(CTX, DID).orElseThrow(), reason);
    }

    private List<String> current() {
        return store.all(CTX).stream().filter(Enrollment::current).map(Enrollment::did).toList();
    }

    @Test
    void enrollingAddsTheNodeAndAsksForTheCrawlGrant() {
        var enrollment = enroll(ORIGIN, "grant-1", null);

        assertThat(enrollment.getContent().state()).isEqualTo(Enrollment.State.ACTIVE);
        assertThat(directory.nodes).extracting(TargetNode::id, TargetNode::targetUrl).containsExactly(tuple(DID, DSP));
        assertThat(crawl.requested).containsExactly(DID + " " + DSP + " " + NOW);
    }

    @Test
    void theSameGrantTwiceIsOneEnrollment() {
        enroll(ORIGIN, "grant-1", null);
        enroll(ORIGIN, "grant-1", null);

        assertThat(store.all(CTX)).hasSize(1);
        assertThat(store.all(CTX).get(0).version()).isEqualTo(2); // requested, then active: not a third write
        assertThat(directory.nodes).hasSize(1);
    }

    @Test
    void anUnresolvedDestinationIsNotCrawledAndIsRetried() {
        resolution = Result.failure("connection refused");

        var enrollment = enroll(ORIGIN, "grant-1", null);

        assertThat(enrollment.getContent().state()).isEqualTo(Enrollment.State.RESOLVING);
        assertThat(enrollment.getContent().reason()).contains("connection refused");
        assertThat(directory.nodes).isEmpty();
        assertThat(crawl.requested).isEmpty();

        resolution = Result.success(DSP);
        reconcile();

        assertThat(store.find(CTX, DID).orElseThrow().state()).isEqualTo(Enrollment.State.ACTIVE);
        assertThat(directory.nodes).hasSize(1);
    }

    @Test
    void aPlainHttpOriginIsRefusedWhenHttpsIsRequired() {
        var result = enroll("http://provider.example", "grant-1", null);

        assertThat(result.failed()).isTrue();
        assertThat(store.all(CTX)).isEmpty();
    }

    @Test
    void withdrawingHidesAtOnceAndRevokesTheCrawlGrant() {
        enroll(ORIGIN, "grant-1", null);

        assertThat(service().withdrawByGrant("grant-1", "revoked by the agent").succeeded()).isTrue();

        assertThat(current()).isEmpty();
        assertThat(directory.nodes).isEmpty();
        assertThat(crawl.revoked).containsExactly(DID);
        assertThat(store.find(CTX, DID).orElseThrow().state()).isEqualTo(Enrollment.State.WITHDRAWN);
    }

    @Test
    void anotherGrantTakesOverTheEnrollment() {
        enroll(ORIGIN, "grant-1", null);

        assertThat(service().rebind("grant-1", "grant-2", NOW.plusSeconds(60)).succeeded()).isTrue();

        var enrollment = store.find(CTX, DID).orElseThrow();
        assertThat(enrollment.state()).isEqualTo(Enrollment.State.ACTIVE);
        assertThat(enrollment.consent().grantId()).isEqualTo("grant-2");
        assertThat(directory.nodes).hasSize(1);
        assertThat(crawl.revoked).isEmpty();
        assertThat(service().withdrawByGrant("grant-1", "revoked by the agent").succeeded()).isTrue();
        assertThat(store.find(CTX, DID).orElseThrow().state()).as("the old grant holds nothing").isEqualTo(Enrollment.State.ACTIVE);
    }

    @Test
    void aRevocationTheAgentDidNotHearIsRetriedButTheAgentIsHiddenAlready() {
        enroll(ORIGIN, "grant-1", null);
        crawl.revokeResult = Result.failure("agent down");

        assertThat(withdraw("withdrawn").failed()).isTrue();

        assertThat(current()).isEmpty();
        assertThat(directory.nodes).isEmpty();
        assertThat(store.find(CTX, DID).orElseThrow().state()).isEqualTo(Enrollment.State.WITHDRAWING);

        crawl.revokeResult = Result.success();
        reconcile();

        assertThat(store.find(CTX, DID).orElseThrow().state()).isEqualTo(Enrollment.State.WITHDRAWN);
    }

    @Test
    void anExpiredCredentialWithdrawsTheEnrollment() {
        enroll(ORIGIN, "grant-1", NOW.plusSeconds(60));
        clock = Clock.fixed(NOW.plusSeconds(61), ZoneOffset.UTC);

        reconcile();

        assertThat(store.find(CTX, DID).orElseThrow().state()).isEqualTo(Enrollment.State.WITHDRAWN);
        assertThat(directory.nodes).isEmpty();
    }

    @Test
    void nodesNobodyEnrolledAreDropped() {
        directory.insert(new TargetNode("legacy", "did:web:legacy", "did:web:legacy", "https://legacy/dsp", CTX, List.of("dsp")));

        reconcile();

        assertThat(directory.nodes).isEmpty();
    }

    @Test
    void theReconcilerRestoresALostNode() {
        enroll(ORIGIN, "grant-1", null);
        directory.nodes.clear();

        reconcile();

        assertThat(directory.nodes).hasSize(1);
    }

    @Test
    void enrollingAgainWithANewGrantStartsFromTheNewConsent() {
        enroll(ORIGIN, "grant-1", null);
        withdraw("withdrawn");
        clock = Clock.fixed(NOW.plusSeconds(600), ZoneOffset.UTC);

        var again = enroll(ORIGIN, "grant-2", null);

        assertThat(again.getContent().state()).isEqualTo(Enrollment.State.ACTIVE);
        assertThat(again.getContent().enrolledAt()).isEqualTo(NOW.plusSeconds(600));
        assertThat(crawl.requested).last().asString().endsWith(NOW.plusSeconds(600).toString());
    }

    @Test
    void enrollingAgainFromTheSamePlaceKeepsTheCrawlGrant() {
        enroll(ORIGIN, "grant-1", null);
        var asked = List.copyOf(crawl.requested);
        clock = Clock.fixed(NOW.plusSeconds(600), ZoneOffset.UTC);

        var again = enroll(ORIGIN, "grant-2", NOW.plusSeconds(9000)).getContent();

        assertThat(again.state()).as("never out of the catalog").isEqualTo(Enrollment.State.ACTIVE);
        assertThat(again.consent().grantId()).isEqualTo("grant-2");
        assertThat(again.consent().expiresAt()).isEqualTo(NOW.plusSeconds(9000));
        assertThat(again.enrolledAt()).isEqualTo(NOW);
        assertThat(directory.nodes).hasSize(1);
        assertThat(crawl.requested).isEqualTo(asked);

        service().withdrawByGrant("grant-1", "revoked by the agent");
        assertThat(current()).as("the old grant holds nothing").containsExactly(DID);
    }

    @Test
    void enrollingAgainFromAnotherPlaceStartsOver() {
        enroll(ORIGIN, "grant-1", null);
        clock = Clock.fixed(NOW.plusSeconds(600), ZoneOffset.UTC);
        resolution = Result.success("https://moved.example/dsp/current");

        var again = enroll("https://moved.example", "grant-2", null).getContent();

        assertThat(again.enrolledAt()).isEqualTo(NOW.plusSeconds(600));
        assertThat(directory.nodes).extracting(TargetNode::targetUrl).containsExactly("https://moved.example/dsp/current");
        assertThat(crawl.requested).hasSize(2);
    }

    @Test
    void enrollingAgainAfterAFailedCrawlStartsOver() {
        enroll(ORIGIN, "grant-1", null);
        service().crawled(CTX, DID, false, "401");
        clock = Clock.fixed(NOW.plusSeconds(600), ZoneOffset.UTC);

        assertThat(enroll(ORIGIN, "grant-2", null).getContent().enrolledAt()).isEqualTo(NOW.plusSeconds(600));
    }

    @Test
    void anAgentReinstalledUnderTheSameNameGetsANewCrawlGrant() {
        enroll(ORIGIN, "grant-1", null);
        service().crawled(CTX, DID, true, null);
        clock = Clock.fixed(NOW.plusSeconds(600), ZoneOffset.UTC);
        enroll(ORIGIN, "grant-2", null);

        service().crawled(CTX, DID, false, "401");
        assertThat(directory.nodes).as("not crawled with a grant the agent does not know").isEmpty();
        reconcile();

        assertThat(store.find(CTX, DID).orElseThrow().state()).isEqualTo(Enrollment.State.ACTIVE);
        assertThat(crawl.requested).last().asString().endsWith(NOW.plusSeconds(600).toString());
    }

    @Test
    void aFailedCrawlAloneChangesNothing() {
        enroll(ORIGIN, "grant-1", null);
        service().crawled(CTX, DID, true, null);
        clock = Clock.fixed(NOW.plusSeconds(600), ZoneOffset.UTC);

        service().crawled(CTX, DID, false, "timeout");

        assertThat(current()).containsExactly(DID);
        assertThat(store.find(CTX, DID).orElseThrow().lastCrawl().error()).isEqualTo("timeout");
    }

    @Test
    void theOperatorsWithdrawalEndsTheGrantFirst() {
        enroll(ORIGIN, "grant-1", null);
        var service = service();
        var told = new ArrayList<String>();
        service.onOperatorWithdrawal((grantId, reason) -> told.add(grantId + ": " + reason + ", " + current()));

        assertThat(service.withdrawByOperator(store.find(CTX, DID).orElseThrow(), "out").succeeded()).isTrue();

        assertThat(told).containsExactly("grant-1: out, [" + DID + "]");
        assertThat(store.find(CTX, DID).orElseThrow().state()).isEqualTo(Enrollment.State.WITHDRAWN);
    }

    @Test
    void anotherReplicaWritingFirstWins() {
        enroll(ORIGIN, "grant-1", null);
        var stale = store.find(CTX, DID).orElseThrow();
        service().crawled(CTX, DID, true, null);

        assertThat(service().withdraw(stale, "late").failed()).isTrue();
        assertThat(current()).containsExactly(DID);
    }

    private static class FakeDirectory implements TargetNodeDirectory {
        final List<TargetNode> nodes = new ArrayList<>();

        @Override
        public List<TargetNode> getAll(String participantContextId) {
            return nodes.stream().filter(n -> n.participantContextId().equals(participantContextId)).toList();
        }

        @Override
        public void insert(TargetNode node) {
            nodes.removeIf(n -> n.id().equals(node.id()));
            nodes.add(node);
        }

        @Override
        public TargetNode remove(String participantContextId, String id) {
            var found = nodes.stream().filter(n -> n.id().equals(id)).findFirst().orElse(null);
            nodes.remove(found);
            return found;
        }
    }

    private static class FakeCrawlAccess implements CrawlAccess {
        final List<String> requested = new ArrayList<>();
        final List<String> revoked = new ArrayList<>();
        Result<Void> revokeResult = Result.success();

        @Override
        public void request(String participantContextId, String did, String baseUrl, String dspUrl, Instant enrolledAt) {
            requested.add(did + " " + dspUrl + " " + enrolledAt);
        }

        @Override
        public Result<Void> revoke(String participantContextId, String did) {
            if (revokeResult.succeeded()) {
                revoked.add(did);
            }
            return revokeResult;
        }

        @Override
        public Optional<Status> status(String participantContextId, String did) {
            return Optional.empty();
        }
    }
}
