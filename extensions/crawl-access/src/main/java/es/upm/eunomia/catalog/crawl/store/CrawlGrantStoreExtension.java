package es.upm.eunomia.catalog.crawl.store;

import es.upm.eunomia.catalog.crawl.CrawlGrantStore;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provider;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.sql.QueryExecutor;
import org.eclipse.edc.transaction.datasource.spi.DataSourceRegistry;
import org.eclipse.edc.transaction.spi.TransactionContext;

import static org.eclipse.edc.sql.SqlPersistenceFeature.FEATURE_KEY;
import static org.eclipse.edc.sql.SqlPersistenceFeature.POSTGRES;

/** Provides the crawl grants store: in PostgreSQL with edc.feature.persistence=postgres; in memory otherwise. */
public final class CrawlGrantStoreExtension {

    private CrawlGrantStoreExtension() {
    }

    @Extension("Crawl grant store (in memory)")
    public static class InMemory implements ServiceExtension {
        @Provider(isDefault = true)
        public CrawlGrantStore inMemoryCrawlGrantStore() {
            return new InMemoryCrawlGrantStore();
        }
    }

    @Extension(value = "Crawl grant store (SQL)", featureKey = FEATURE_KEY, featureValue = POSTGRES)
    public static class Sql implements ServiceExtension {

        @Setting(key = "edc.sql.store.gnapgrant.datasource", defaultValue = DataSourceRegistry.DEFAULT_DATASOURCE,
                description = "Datasource of the catalog's crawl grants")
        private String dataSourceName;
        @Inject
        private DataSourceRegistry dataSourceRegistry;
        @Inject
        private TransactionContext transactionContext;
        @Inject
        private QueryExecutor queryExecutor;

        private SqlCrawlGrantStore store;

        @Provider
        public CrawlGrantStore sqlCrawlGrantStore() {
            store = new SqlCrawlGrantStore(dataSourceRegistry, dataSourceName, transactionContext, queryExecutor);
            return store;
        }

        /** The datasources exist only once every extension is initialised. */
        @Override
        public void start() {
            store.createSchema();
        }
    }
}
