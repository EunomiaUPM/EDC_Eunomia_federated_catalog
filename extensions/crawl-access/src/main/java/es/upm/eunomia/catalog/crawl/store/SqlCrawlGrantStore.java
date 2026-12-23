package es.upm.eunomia.catalog.crawl.store;

import es.upm.eunomia.catalog.common.store.SqlTable;
import es.upm.eunomia.catalog.common.store.SqlVersionedStore;
import es.upm.eunomia.catalog.crawl.CrawlGrant;
import es.upm.eunomia.catalog.crawl.CrawlGrantStore;
import es.upm.eunomia.catalog.crawl.CrawlTarget;
import es.upm.eunomia.catalog.spi.CrawlAccess;
import org.eclipse.edc.sql.QueryExecutor;
import org.eclipse.edc.transaction.datasource.spi.DataSourceRegistry;
import org.eclipse.edc.transaction.spi.TransactionContext;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** Crawl grants in PostgreSQL, table {@code edc_gnap_grant}. */
public class SqlCrawlGrantStore extends SqlVersionedStore<CrawlGrant> implements CrawlGrantStore {

    private static final String TABLE = "edc_gnap_grant";
    private static final String BY_KEY = "participant_context_id = ? AND peer_id = ?";
    private static final List<String> COLUMNS = List.of("participant_context_id", "peer_id", "state", "base_url", "dsp_base",
            "gate_url", "callback_id", "client_nonce", "as_nonce", "continue_uri", "continue_token", "access_token",
            "access_expires_at", "manage_uri", "manage_token", "manage_expires_at", "error", "updated_at", "version");
    private static final String DDL = """
            CREATE TABLE IF NOT EXISTS %1$s (
                participant_context_id VARCHAR NOT NULL,
                peer_id                VARCHAR NOT NULL,
                state                  VARCHAR NOT NULL,
                base_url               VARCHAR,
                dsp_base               VARCHAR,
                gate_url               VARCHAR,
                callback_id            VARCHAR,
                client_nonce           VARCHAR,
                as_nonce               VARCHAR,
                continue_uri           VARCHAR,
                continue_token         VARCHAR,
                access_token           VARCHAR,
                access_expires_at      BIGINT,
                manage_uri             VARCHAR,
                manage_token           VARCHAR,
                manage_expires_at      BIGINT,
                error                  VARCHAR,
                updated_at             BIGINT NOT NULL,
                version                BIGINT NOT NULL,
                PRIMARY KEY (participant_context_id, peer_id)
            );
            CREATE UNIQUE INDEX IF NOT EXISTS %1$s_callback_id ON %1$s (callback_id);
            """.formatted(TABLE);

    public SqlCrawlGrantStore(DataSourceRegistry dataSources, String dataSourceName, TransactionContext transactions, QueryExecutor queries) {
        super(dataSources, dataSourceName, transactions, queries, new SqlTable(TABLE, COLUMNS.subList(0, 2), COLUMNS, DDL));
    }

    @Override
    public Optional<CrawlGrant> find(String participantContextId, String did) {
        return selectFirst(BY_KEY, participantContextId, did);
    }

    @Override
    public Optional<CrawlGrant> findByCallbackId(String callbackId) {
        return selectFirst("callback_id = ?", callbackId);
    }

    @Override
    public void delete(String participantContextId, String did) {
        delete(BY_KEY, participantContextId, did);
    }

    @Override
    protected List<Object> values(CrawlGrant grant) {
        var target = grant.target();
        var interaction = grant.interaction();
        var tokens = grant.tokens();
        return row(target.participantContextId(), target.did(), grant.state().name(), target.baseUrl(), target.dspUrl(),
                grant.gateUrl(), interaction.callbackId(), interaction.clientNonce(), interaction.serverNonce(),
                interaction.continueUri(), interaction.continueToken(), tokens.accessToken(), millis(tokens.accessExpiresAt()),
                tokens.manageUri(), tokens.manageToken(), millis(tokens.manageExpiresAt()), grant.error(),
                millis(grant.updatedAt()), grant.version());
    }

    @Override
    protected CrawlGrant map(ResultSet row) throws SQLException {
        var target = new CrawlTarget(row.getString("participant_context_id"), row.getString("peer_id"),
                row.getString("base_url"), row.getString("dsp_base"));
        var interaction = new CrawlGrant.Interaction(row.getString("callback_id"), row.getString("client_nonce"),
                row.getString("as_nonce"), row.getString("continue_uri"), row.getString("continue_token"));
        var tokens = new CrawlGrant.Tokens(row.getString("access_token"), instant(row, "access_expires_at"),
                row.getString("manage_uri"), row.getString("manage_token"), instant(row, "manage_expires_at"));
        return new CrawlGrant(target, CrawlAccess.State.valueOf(row.getString("state")), row.getString("gate_url"),
                interaction, tokens, row.getString("error"), instant(row, "updated_at"), row.getLong("version"));
    }
}
