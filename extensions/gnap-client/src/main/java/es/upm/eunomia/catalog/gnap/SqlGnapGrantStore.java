package es.upm.eunomia.catalog.gnap;

import org.eclipse.edc.spi.persistence.EdcPersistenceException;
import org.eclipse.edc.sql.QueryExecutor;
import org.eclipse.edc.transaction.datasource.spi.DataSourceRegistry;
import org.eclipse.edc.transaction.spi.TransactionContext;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;

/**
 * Grants in PostgreSQL, shared by every replica. EDC 1.0 no longer creates schemas and its migration image knows
 * nothing of this table, so {@link #createSchema()} creates it if missing ({@code CREATE ... IF NOT EXISTS}).
 */
public class SqlGnapGrantStore implements GnapGrantStore {

    static final String TABLE = "edc_gnap_grant";
    private static final String COLUMNS = "participant_context_id, peer_id, state, base_url, dsp_base, gate_url, callback_id, "
            + "client_nonce, as_nonce, continue_uri, continue_token, access_token, access_expires_at, manage_uri, manage_token, "
            + "manage_expires_at, error, updated_at, version";
    static final String SCHEMA = """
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

    private final DataSourceRegistry dataSources;
    private final String dataSourceName;
    private final TransactionContext transactions;
    private final QueryExecutor queries;

    public SqlGnapGrantStore(DataSourceRegistry dataSources, String dataSourceName, TransactionContext transactions, QueryExecutor queries) {
        this.dataSources = dataSources;
        this.dataSourceName = dataSourceName;
        this.transactions = transactions;
        this.queries = queries;
    }

    public void createSchema() {
        transactions.execute(() -> {
            try (var connection = connection()) {
                queries.execute(connection, SCHEMA);
            } catch (SQLException e) {
                throw new EdcPersistenceException(e);
            }
        });
    }

    @Override
    public Optional<GnapGrant> find(String participantContextId, String peerId) {
        return select("participant_context_id = ? AND peer_id = ?", participantContextId, peerId);
    }

    @Override
    public Optional<GnapGrant> findByCallbackId(String callbackId) {
        return select("callback_id = ?", callbackId);
    }

    @Override
    public Optional<GnapGrant> create(GnapGrant grant) {
        var stored = InMemoryGnapGrantStore.withVersion(grant, 1);
        var sql = "INSERT INTO %s (%s) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING"
                .formatted(TABLE, COLUMNS);
        var inserted = transactions.execute(() -> {
            try (var connection = connection()) {
                return queries.execute(connection, sql, values(stored));
            } catch (SQLException e) {
                throw new EdcPersistenceException(e);
            }
        });
        return inserted == 1 ? Optional.of(stored) : Optional.empty();
    }

    @Override
    public Optional<GnapGrant> update(GnapGrant current, GnapGrant next) {
        var stored = InMemoryGnapGrantStore.withVersion(next, current.version() + 1);
        var sql = ("UPDATE %s SET state = ?, base_url = ?, dsp_base = ?, gate_url = ?, callback_id = ?, client_nonce = ?, "
                + "as_nonce = ?, continue_uri = ?, continue_token = ?, access_token = ?, access_expires_at = ?, manage_uri = ?, "
                + "manage_token = ?, manage_expires_at = ?, error = ?, updated_at = ?, version = ? "
                + "WHERE participant_context_id = ? AND peer_id = ? AND version = ?").formatted(TABLE);
        var all = values(stored);
        var arguments = new Object[all.length - 2 + 3];
        System.arraycopy(all, 2, arguments, 0, all.length - 2);
        arguments[all.length - 2] = current.participantContextId();
        arguments[all.length - 1] = current.peerId();
        arguments[all.length] = current.version();
        var updated = transactions.execute(() -> {
            try (var connection = connection()) {
                return queries.execute(connection, sql, arguments);
            } catch (SQLException e) {
                throw new EdcPersistenceException(e);
            }
        });
        return updated == 1 ? Optional.of(stored) : Optional.empty();
    }

    @Override
    public void delete(String participantContextId, String peerId) {
        transactions.execute(() -> {
            try (var connection = connection()) {
                queries.execute(connection, "DELETE FROM %s WHERE participant_context_id = ? AND peer_id = ?".formatted(TABLE),
                        participantContextId, peerId);
            } catch (SQLException e) {
                throw new EdcPersistenceException(e);
            }
        });
    }

    private Optional<GnapGrant> select(String where, Object... arguments) {
        var sql = "SELECT %s FROM %s WHERE %s".formatted(COLUMNS, TABLE, where);
        return transactions.execute(() -> {
            try (var connection = connection()) {
                return Optional.ofNullable(queries.single(connection, false, SqlGnapGrantStore::map, sql, arguments));
            } catch (SQLException e) {
                throw new EdcPersistenceException(e);
            }
        });
    }

    private Connection connection() throws SQLException {
        var dataSource = dataSources.resolve(dataSourceName);
        if (dataSource == null) {
            throw new EdcPersistenceException("No datasource " + dataSourceName);
        }
        return dataSource.getConnection();
    }

    private static Object[] values(GnapGrant g) {
        return new Object[]{g.participantContextId(), g.peerId(), g.state().name(), g.baseUrl(), g.dspBase(), g.gateUrl(),
                g.callbackId(), g.clientNonce(), g.asNonce(), g.continueUri(), g.continueToken(), g.accessToken(),
                millis(g.accessExpiresAt()), g.manageUri(), g.manageToken(), millis(g.manageExpiresAt()), g.error(),
                millis(g.updatedAt()), g.version()};
    }

    private static GnapGrant map(ResultSet rs) throws SQLException {
        return new GnapGrant(rs.getString("participant_context_id"), rs.getString("peer_id"),
                GnapGrant.State.valueOf(rs.getString("state")), rs.getString("base_url"), rs.getString("dsp_base"),
                rs.getString("gate_url"), rs.getString("callback_id"), rs.getString("client_nonce"), rs.getString("as_nonce"),
                rs.getString("continue_uri"), rs.getString("continue_token"), rs.getString("access_token"),
                instant(rs, "access_expires_at"), rs.getString("manage_uri"), rs.getString("manage_token"),
                instant(rs, "manage_expires_at"), rs.getString("error"), instant(rs, "updated_at"), rs.getLong("version"));
    }

    private static Long millis(Instant instant) {
        return instant == null ? null : instant.toEpochMilli();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getLong(column);
        return rs.wasNull() ? null : Instant.ofEpochMilli(value);
    }
}
