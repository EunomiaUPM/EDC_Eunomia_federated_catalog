package es.upm.eunomia.catalog.gate.store;

import es.upm.eunomia.catalog.gate.GateGrant;
import es.upm.eunomia.catalog.gate.Purpose;
import org.eclipse.edc.sql.SqlQueryExecutor;
import org.eclipse.edc.transaction.datasource.spi.DataSourceRegistry;
import org.eclipse.edc.transaction.spi.NoopTransactionContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("integration")
@Testcontainers
class SqlGateGrantStoreIntegrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    private static SqlGateGrantStore store;
    private final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    @BeforeAll
    static void createStore() {
        var dataSource = new PGSimpleDataSource();
        dataSource.setURL(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        var registry = mock(DataSourceRegistry.class);
        when(registry.resolve("default")).thenReturn(dataSource);
        store = new SqlGateGrantStore(registry, "default", new NoopTransactionContext(), new SqlQueryExecutor());
        store.createSchema();
        store.createSchema(); // idempotent
    }

    @Test
    void storesAndFindsEveryField() {
        var created = store.save(null, approved("a", "ctx-1", "did:web:a", now)).orElseThrow();

        var read = store.find("a").orElseThrow();
        assertThat(read).isEqualTo(created);
        assertThat(read.version()).isEqualTo(1);
        assertThat(store.findByContinueId("continue-a")).contains(read);
        assertThat(store.findByVerificationState("state-a")).contains(read);
        assertThat(store.findByManageId("manage-a")).contains(read);
        assertThat(store.findByAccessTokenHash("access-a")).contains(read);
        assertThat(store.findByAccessTokenHash("manage-a")).isEmpty();
    }

    @Test
    void aNewGrantLeavesItsUnknownFieldsEmpty() {
        var fresh = new GateGrant("fresh", "ctx-2", Set.of(), Set.of(Purpose.READ), GateGrant.State.AWAITING_PRESENTATION,
                new GateGrant.Client("{}", "Agent", null),
                new GateGrant.Interaction("https://c/gate", "https://a/finish", "cn", "sha-256", "sn", "state-fresh", "vn", null, now),
                new GateGrant.Continuation("continue-fresh", "hash"),
                new GateGrant.Holder(null, null, null, null), new GateGrant.Tokens(null, null, null, null, null), null, now, now, 0);

        assertThat(store.save(null, fresh)).contains(fresh.withVersion(1));
        assertThat(store.find("fresh")).contains(fresh.withVersion(1));
    }

    @Test
    void aStaleUpdateLoses() {
        var created = store.save(null, approved("b", "ctx-3", "did:web:b", now)).orElseThrow();

        assertThat(store.save(created, created.withVersion(created.version()))).isPresent();
        assertThat(store.save(created, created)).isEmpty();
        assertThat(store.save(null, created)).as("the id is taken").isEmpty();
    }

    @Test
    void listsTheActiveGrantsOfAnAgentAndTheLatestOfAContext() {
        store.save(null, approved("c1", "ctx-4", "did:web:c", now));
        store.save(null, approved("c2", "ctx-4", "did:web:c", now.plusSeconds(1)));
        store.save(null, ended("c3", GateGrant.State.REVOKED));
        store.save(null, ended("c4", GateGrant.State.REJECTED));

        assertThat(store.activeOf("ctx-4", "did:web:c")).extracting(GateGrant::id).containsExactlyInAnyOrder("c1", "c2");
        assertThat(store.activeOf("other", "did:web:c")).isEmpty();
        assertThat(store.active()).extracting(GateGrant::id).contains("c1", "c2").doesNotContain("c3", "c4");
        assertThat(store.latest("ctx-4", 3)).extracting(GateGrant::id).containsExactly("c4", "c3", "c2");
    }

    private GateGrant ended(String id, GateGrant.State state) {
        var grant = approved(id, "ctx-4", "did:web:c", now);
        var created = state == GateGrant.State.REJECTED ? now.plusSeconds(20) : now.plusSeconds(10);
        return new GateGrant(id, grant.participantContextId(), grant.purposes(), grant.requested(), state, grant.client(),
                grant.interaction(), grant.continuation(), grant.holder(), grant.tokens(), "ended", created, created, 0);
    }

    private GateGrant approved(String id, String context, String did, Instant createdAt) {
        return new GateGrant(id, context, Set.of(Purpose.ENROLL), Set.of(Purpose.ENROLL, Purpose.READ), GateGrant.State.PRESENTED,
                new GateGrant.Client("{\"proof\":\"httpsig\"}", "Agent " + id, "ds-agent"),
                new GateGrant.Interaction("https://c/gate", "https://a/finish", "cn", "sha-512", "sn", "state-" + id, "vn", "ref", createdAt),
                new GateGrant.Continuation("continue-" + id, "continue-hash"),
                new GateGrant.Holder(did, createdAt.plusSeconds(1), "[]", createdAt.plusSeconds(2)),
                new GateGrant.Tokens("access-" + id, createdAt.plusSeconds(3), "manage-" + id, "manage-hash", createdAt.plusSeconds(4)),
                "a reason", createdAt, createdAt.plusSeconds(5), 0);
    }
}
