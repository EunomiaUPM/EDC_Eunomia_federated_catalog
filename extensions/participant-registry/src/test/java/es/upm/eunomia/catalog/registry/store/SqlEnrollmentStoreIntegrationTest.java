package es.upm.eunomia.catalog.registry.store;

import es.upm.eunomia.catalog.registry.Enrollment;
import es.upm.eunomia.catalog.spi.Consent;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("integration")
@Testcontainers
class SqlEnrollmentStoreIntegrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    private static SqlEnrollmentStore store;
    private final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    @BeforeAll
    static void createStore() {
        var dataSource = new PGSimpleDataSource();
        dataSource.setURL(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        var registry = mock(DataSourceRegistry.class);
        when(registry.resolve("default")).thenReturn(dataSource);
        store = new SqlEnrollmentStore(registry, "default", new NoopTransactionContext(), new SqlQueryExecutor());
        store.createSchema();
        store.createSchema(); // idempotent
    }

    @Test
    void storesAndFindsEveryField() {
        var created = store.save(null, enrollment("did:web:a", Enrollment.State.ACTIVE, "grant-a")).orElseThrow();

        assertThat(created.version()).isEqualTo(1);
        assertThat(store.find("ctx", "did:web:a")).contains(created);
        assertThat(store.findByGrant("grant-a")).contains(created);
        assertThat(store.find("other", "did:web:a")).isEmpty();
    }

    @Test
    void aNewConsentLeavesTheUnknownFieldsEmpty() {
        var fresh = new Enrollment(new Consent("ctx", "did:web:b", null, "https://b", "grant-b", null), Enrollment.State.RESOLVING,
                null, null, now, new Enrollment.LastCrawl(null, null), now, 0);

        assertThat(store.save(null, fresh)).contains(fresh.withVersion(1));
        assertThat(store.find("ctx", "did:web:b")).contains(fresh.withVersion(1));
    }

    @Test
    void aStaleUpdateLoses() {
        var created = store.save(null, enrollment("did:web:c", Enrollment.State.ACTIVE, "grant-c")).orElseThrow();

        assertThat(store.save(created, created)).isPresent();
        assertThat(store.save(created, created)).isEmpty();
        assertThat(store.save(null, created)).as("the agent is there").isEmpty();
    }

    @Test
    void onlyWithdrawnEnrollmentsNeedNoMoreWork() {
        store.save(null, enrollment("did:web:d", Enrollment.State.WITHDRAWN, "grant-d"));
        store.save(null, enrollment("did:web:e", Enrollment.State.WITHDRAWING, "grant-e"));

        assertThat(store.pending()).extracting(Enrollment::did).contains("did:web:e").doesNotContain("did:web:d");
        assertThat(store.all("ctx")).extracting(Enrollment::did).contains("did:web:d", "did:web:e").isSorted();
    }

    private Enrollment enrollment(String did, Enrollment.State state, String grantId) {
        return new Enrollment(new Consent("ctx", did, "Agent", "https://agent", grantId, now.plusSeconds(60)), state,
                "https://agent/dsp", "a reason", now, new Enrollment.LastCrawl(now.plusSeconds(1), "timeout"), now.plusSeconds(2), 0);
    }
}
