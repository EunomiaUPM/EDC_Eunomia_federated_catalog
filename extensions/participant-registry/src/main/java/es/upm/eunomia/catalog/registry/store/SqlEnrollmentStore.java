package es.upm.eunomia.catalog.registry.store;

import es.upm.eunomia.catalog.common.store.SqlTable;
import es.upm.eunomia.catalog.common.store.SqlVersionedStore;
import es.upm.eunomia.catalog.registry.Enrollment;
import es.upm.eunomia.catalog.registry.EnrollmentStore;
import es.upm.eunomia.catalog.spi.Consent;
import org.eclipse.edc.sql.QueryExecutor;
import org.eclipse.edc.transaction.datasource.spi.DataSourceRegistry;
import org.eclipse.edc.transaction.spi.TransactionContext;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** Enrollments in PostgreSQL, table {@code edc_participant_enrollment}. */
public class SqlEnrollmentStore extends SqlVersionedStore<Enrollment> implements EnrollmentStore {

    private static final String TABLE = "edc_participant_enrollment";
    private static final List<String> COLUMNS = List.of("participant_context_id", "did", "state", "display_name", "origin",
            "dsp_url", "grant_id", "expires_at", "reason", "enrolled_at", "crawled_at", "crawl_error", "updated_at", "version");
    private static final String DDL = """
            CREATE TABLE IF NOT EXISTS %1$s (
                participant_context_id VARCHAR NOT NULL,
                did                    VARCHAR NOT NULL,
                state                  VARCHAR NOT NULL,
                display_name           VARCHAR,
                origin                 VARCHAR NOT NULL,
                dsp_url                VARCHAR,
                grant_id               VARCHAR,
                expires_at             BIGINT,
                reason                 VARCHAR,
                enrolled_at            BIGINT NOT NULL,
                crawled_at             BIGINT,
                crawl_error            VARCHAR,
                updated_at             BIGINT NOT NULL,
                version                BIGINT NOT NULL,
                PRIMARY KEY (participant_context_id, did)
            );
            CREATE INDEX IF NOT EXISTS %1$s_grant_id ON %1$s (grant_id);
            """.formatted(TABLE);

    public SqlEnrollmentStore(DataSourceRegistry dataSources, String dataSourceName, TransactionContext transactions, QueryExecutor queries) {
        super(dataSources, dataSourceName, transactions, queries, new SqlTable(TABLE, COLUMNS.subList(0, 2), COLUMNS, DDL));
    }

    @Override
    public Optional<Enrollment> find(String participantContextId, String did) {
        return selectFirst("participant_context_id = ? AND did = ?", participantContextId, did);
    }

    @Override
    public Optional<Enrollment> findByGrant(String grantId) {
        return selectFirst("grant_id = ?", grantId);
    }

    @Override
    public List<Enrollment> all(String participantContextId) {
        return select("participant_context_id = ? ORDER BY did", participantContextId);
    }

    @Override
    public List<Enrollment> pending() {
        return select("state <> ?", Enrollment.State.WITHDRAWN.name());
    }

    @Override
    protected List<Object> values(Enrollment enrollment) {
        var consent = enrollment.consent();
        return row(consent.participantContextId(), consent.did(), enrollment.state().name(), consent.displayName(),
                consent.origin(), enrollment.dspUrl(), consent.grantId(), millis(consent.expiresAt()), enrollment.reason(),
                millis(enrollment.enrolledAt()), millis(enrollment.lastCrawl().at()), enrollment.lastCrawl().error(),
                millis(enrollment.updatedAt()), enrollment.version());
    }

    @Override
    protected Enrollment map(ResultSet row) throws SQLException {
        var consent = new Consent(row.getString("participant_context_id"), row.getString("did"), row.getString("display_name"),
                row.getString("origin"), row.getString("grant_id"), instant(row, "expires_at"));
        return new Enrollment(consent, Enrollment.State.valueOf(row.getString("state")), row.getString("dsp_url"),
                row.getString("reason"), instant(row, "enrolled_at"),
                new Enrollment.LastCrawl(instant(row, "crawled_at"), row.getString("crawl_error")),
                instant(row, "updated_at"), row.getLong("version"));
    }
}
