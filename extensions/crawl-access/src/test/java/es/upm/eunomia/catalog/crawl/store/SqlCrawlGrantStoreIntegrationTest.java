package es.upm.eunomia.catalog.crawl.store;

import es.upm.eunomia.catalog.crawl.CrawlGrant;
import es.upm.eunomia.catalog.crawl.CrawlTarget;
import es.upm.eunomia.catalog.gnap.GnapResponse;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.sql.QueryExecutor;
import org.eclipse.edc.sql.SqlQueryExecutor;
import org.eclipse.edc.transaction.datasource.spi.DataSourceRegistry;
import org.eclipse.edc.transaction.spi.NoopTransactionContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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
class SqlCrawlGrantStoreIntegrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    private static SqlCrawlGrantStore store;
    private final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    @BeforeAll
    static void createStore() {
        var dataSource = new PGSimpleDataSource();
        dataSource.setURL(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        var registry = mock(DataSourceRegistry.class);
        when(registry.resolve("default")).thenReturn(dataSource);
        QueryExecutor queries = new SqlQueryExecutor();
        store = new SqlCrawlGrantStore(registry, "default", new NoopTransactionContext(), queries);
        store.createSchema();
        store.createSchema(); // idempotent
    }

    @BeforeEach
    void clean() {
        store.delete("ctx", "did:jwk:p");
    }

    @Test
    void storesAndReadsEveryField() {
        var pending = CrawlGrant.requested(new CrawlTarget("ctx", "did:jwk:p", "http://b", "http://b/dsp"), "http://b/gate", "cb-1", "nonce", now);
        var created = store.save(null, pending).orElseThrow();
        var waiting = store.save(created, created.waiting("as", new GnapResponse.Continuation("http://b/cont", "cont", null), now)).orElseThrow();
        var approved = store.save(waiting, waiting.approved(new GnapResponse.AccessToken("tok", 3600L, "http://b/m", "mng", 604800L), now))
                .orElseThrow();

        var read = store.find("ctx", "did:jwk:p").orElseThrow();
        assertThat(read).isEqualTo(approved);
        assertThat(read.version()).isEqualTo(3);
        assertThat(read.tokens().accessExpiresAt()).isEqualTo(now.plusSeconds(3600));
        assertThat(store.findByCallbackId("cb-1")).contains(read);
    }

    @Test
    void secondCreateAndStaleUpdateLose() {
        var pending = CrawlGrant.requested(new CrawlTarget("ctx", "did:jwk:p", "http://b", "http://b/dsp"), "http://b/gate", "cb-2", "nonce", now);
        var created = store.save(null, pending).orElseThrow();

        assertThat(store.save(null, CrawlGrant.requested(new CrawlTarget("ctx", "did:jwk:p", "x", "x"), "x", "cb-3", "n", now))).isEmpty();
        assertThat(store.save(created, created.failed("first", now))).isPresent();
        assertThat(store.save(created, created.failed("stale", now))).isEmpty();
        assertThat(store.find("ctx", "did:jwk:p").orElseThrow().error()).isEqualTo("first");
    }

    @Test
    void deletes() {
        store.save(null, CrawlGrant.requested(new CrawlTarget("ctx", "did:jwk:p", "b", "d"), "g", "cb-4", "n", now));

        store.delete("ctx", "did:jwk:p");

        assertThat(store.find("ctx", "did:jwk:p")).isEmpty();
    }
}
