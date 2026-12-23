package es.upm.eunomia.catalog.gate.store;

import es.upm.eunomia.catalog.gate.GateGrantStore;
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

/** Provides the gate's grant store: in PostgreSQL with edc.feature.persistence=postgres; in memory otherwise. */
public final class GateGrantStoreExtension {

    private GateGrantStoreExtension() {
    }

    @Extension("Gate grant store (in memory)")
    public static class InMemory implements ServiceExtension {
        @Provider(isDefault = true)
        public GateGrantStore inMemoryGateGrantStore() {
            return new InMemoryGateGrantStore();
        }
    }

    @Extension(value = "Gate grant store (SQL)", featureKey = FEATURE_KEY, featureValue = POSTGRES)
    public static class Sql implements ServiceExtension {

        @Setting(key = "edc.sql.store.gategrant.datasource", defaultValue = DataSourceRegistry.DEFAULT_DATASOURCE,
                description = "Datasource of the grants the catalog's gate issues")
        private String dataSourceName;
        @Inject
        private DataSourceRegistry dataSourceRegistry;
        @Inject
        private TransactionContext transactionContext;
        @Inject
        private QueryExecutor queryExecutor;

        private SqlGateGrantStore store;

        @Provider
        public GateGrantStore sqlGateGrantStore() {
            store = new SqlGateGrantStore(dataSourceRegistry, dataSourceName, transactionContext, queryExecutor);
            return store;
        }

        /** The datasources exist only once every extension is initialised. */
        @Override
        public void start() {
            store.createSchema();
        }
    }
}
