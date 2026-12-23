package es.upm.eunomia.catalog.registry.store;

import es.upm.eunomia.catalog.registry.EnrollmentStore;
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

/** The enrollments in PostgreSQL with edc.feature.persistence=postgres; in memory otherwise. */
public final class EnrollmentStoreExtension {

    private EnrollmentStoreExtension() {
    }

    @Extension("Enrollment store (in memory)")
    public static class InMemory implements ServiceExtension {
        @Provider(isDefault = true)
        public EnrollmentStore inMemoryEnrollmentStore() {
            return new InMemoryEnrollmentStore();
        }
    }

    @Extension(value = "Enrollment store (SQL)", featureKey = FEATURE_KEY, featureValue = POSTGRES)
    public static class Sql implements ServiceExtension {

        @Setting(key = "edc.sql.store.enrollment.datasource", defaultValue = DataSourceRegistry.DEFAULT_DATASOURCE,
                description = "Datasource of the participant enrollments")
        private String dataSourceName;

        @Inject
        private DataSourceRegistry dataSourceRegistry;
        @Inject
        private TransactionContext transactionContext;
        @Inject
        private QueryExecutor queryExecutor;

        private SqlEnrollmentStore store;

        @Provider
        public EnrollmentStore sqlEnrollmentStore() {
            store = new SqlEnrollmentStore(dataSourceRegistry, dataSourceName, transactionContext, queryExecutor);
            return store;
        }

        /** The datasources exist only once every extension is initialised. */
        @Override
        public void start() {
            store.createSchema();
        }
    }
}
