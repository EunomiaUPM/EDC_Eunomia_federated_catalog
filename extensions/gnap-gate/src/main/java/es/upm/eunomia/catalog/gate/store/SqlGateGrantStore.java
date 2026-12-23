package es.upm.eunomia.catalog.gate.store;

import es.upm.eunomia.catalog.common.store.SqlTable;
import es.upm.eunomia.catalog.common.store.SqlVersionedStore;
import es.upm.eunomia.catalog.gate.GateGrant;
import es.upm.eunomia.catalog.gate.GateGrantStore;
import es.upm.eunomia.catalog.gate.Purpose;
import org.eclipse.edc.sql.QueryExecutor;
import org.eclipse.edc.transaction.datasource.spi.DataSourceRegistry;
import org.eclipse.edc.transaction.spi.TransactionContext;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** The gate's grants in PostgreSQL, table {@code edc_gnap_gate_grant}. */
public class SqlGateGrantStore extends SqlVersionedStore<GateGrant> implements GateGrantStore {

    private static final String TABLE = "edc_gnap_gate_grant";
    /** {@link GateGrant#active()} in SQL. */
    private static final String ACTIVE = "manage_id IS NOT NULL AND state NOT IN ('REVOKED', 'REJECTED')";
    private static final List<String> COLUMNS = List.of("id", "participant_context_id", "purposes", "requested", "state", "client_key",
            "display_name", "class_id", "grant_endpoint", "finish_uri", "client_nonce", "hash_method", "as_nonce", "continue_id",
            "continue_token_hash", "interact_ref", "verification_state", "verification_nonce", "holder_did",
            "credential_expires_at", "status_entries", "verified_at", "reason", "access_token_hash", "access_expires_at", "manage_id",
            "manage_token_hash", "manage_expires_at", "created_at", "interaction_at", "updated_at", "version");
    private static final String DDL = """
            CREATE TABLE IF NOT EXISTS %1$s (
                id                     VARCHAR PRIMARY KEY,
                participant_context_id VARCHAR NOT NULL,
                purposes               VARCHAR NOT NULL,
                requested              VARCHAR NOT NULL,
                state                  VARCHAR NOT NULL,
                client_key             VARCHAR NOT NULL,
                display_name           VARCHAR,
                class_id               VARCHAR,
                grant_endpoint         VARCHAR NOT NULL,
                finish_uri             VARCHAR NOT NULL,
                client_nonce           VARCHAR NOT NULL,
                hash_method            VARCHAR NOT NULL,
                as_nonce               VARCHAR NOT NULL,
                continue_id            VARCHAR NOT NULL UNIQUE,
                continue_token_hash    VARCHAR,
                interact_ref           VARCHAR,
                verification_state     VARCHAR UNIQUE,
                verification_nonce     VARCHAR,
                holder_did             VARCHAR,
                credential_expires_at  BIGINT,
                status_entries         VARCHAR,
                verified_at            BIGINT,
                reason                 VARCHAR,
                access_token_hash      VARCHAR UNIQUE,
                access_expires_at      BIGINT,
                manage_id              VARCHAR UNIQUE,
                manage_token_hash      VARCHAR,
                manage_expires_at      BIGINT,
                created_at             BIGINT NOT NULL,
                interaction_at         BIGINT NOT NULL,
                updated_at             BIGINT NOT NULL,
                version                BIGINT NOT NULL
            );
            CREATE INDEX IF NOT EXISTS %1$s_manage ON %1$s (state) WHERE manage_id IS NOT NULL;
            CREATE INDEX IF NOT EXISTS %1$s_latest ON %1$s (participant_context_id, created_at DESC);
            """.formatted(TABLE);

    public SqlGateGrantStore(DataSourceRegistry dataSources, String dataSourceName, TransactionContext transactions, QueryExecutor queries) {
        super(dataSources, dataSourceName, transactions, queries, new SqlTable(TABLE, List.of("id"), COLUMNS, DDL));
    }

    @Override
    public Optional<GateGrant> find(String id) {
        return selectFirst("id = ?", id);
    }

    @Override
    public Optional<GateGrant> findByContinueId(String continueId) {
        return selectFirst("continue_id = ?", continueId);
    }

    @Override
    public Optional<GateGrant> findByVerificationState(String state) {
        return selectFirst("verification_state = ?", state);
    }

    @Override
    public Optional<GateGrant> findByManageId(String manageId) {
        return selectFirst("manage_id = ?", manageId);
    }

    @Override
    public Optional<GateGrant> findByAccessTokenHash(String hash) {
        return selectFirst("access_token_hash = ?", hash);
    }

    @Override
    public List<GateGrant> active() {
        return select(ACTIVE);
    }

    @Override
    public List<GateGrant> activeOf(String participantContextId, String holderDid) {
        return select("participant_context_id = ? AND holder_did = ? AND " + ACTIVE, participantContextId, holderDid);
    }

    @Override
    public List<GateGrant> latest(String participantContextId, int limit) {
        return select("participant_context_id = ? ORDER BY created_at DESC LIMIT ?", participantContextId, limit);
    }

    @Override
    protected List<Object> values(GateGrant grant) {
        var client = grant.client();
        var interaction = grant.interaction();
        var holder = grant.holder();
        var tokens = grant.tokens();
        return row(grant.id(), grant.participantContextId(), encode(grant.purposes()), encode(grant.requested()), grant.state().name(),
                client.keyJson(), client.displayName(), client.classId(),
                interaction.grantEndpoint(), interaction.finishUri(), interaction.clientNonce(), interaction.hashMethod(), interaction.serverNonce(),
                grant.continuation().id(), grant.continuation().tokenHash(),
                interaction.interactRef(), interaction.verificationState(), interaction.verificationNonce(),
                holder.did(), millis(holder.credentialExpiresAt()), holder.statusEntries(), millis(holder.verifiedAt()),
                grant.reason(), tokens.accessHash(), millis(tokens.accessExpiresAt()),
                tokens.manageId(), tokens.manageHash(), millis(tokens.manageExpiresAt()),
                millis(grant.createdAt()), millis(interaction.startedAt()), millis(grant.updatedAt()), grant.version());
    }

    @Override
    protected GateGrant map(ResultSet row) throws SQLException {
        var client = new GateGrant.Client(row.getString("client_key"), row.getString("display_name"), row.getString("class_id"));
        var interaction = new GateGrant.Interaction(row.getString("grant_endpoint"), row.getString("finish_uri"),
                row.getString("client_nonce"), row.getString("hash_method"), row.getString("as_nonce"),
                row.getString("verification_state"), row.getString("verification_nonce"), row.getString("interact_ref"),
                instant(row, "interaction_at"));
        var continuation = new GateGrant.Continuation(row.getString("continue_id"), row.getString("continue_token_hash"));
        var holder = new GateGrant.Holder(row.getString("holder_did"), instant(row, "credential_expires_at"),
                row.getString("status_entries"), instant(row, "verified_at"));
        var tokens = new GateGrant.Tokens(row.getString("access_token_hash"), instant(row, "access_expires_at"),
                row.getString("manage_id"), row.getString("manage_token_hash"), instant(row, "manage_expires_at"));
        return new GateGrant(row.getString("id"), row.getString("participant_context_id"), decode(row.getString("purposes")),
                decode(row.getString("requested")), GateGrant.State.valueOf(row.getString("state")), client, interaction,
                continuation, holder, tokens, row.getString("reason"), instant(row, "created_at"), instant(row, "updated_at"),
                row.getLong("version"));
    }

    /** {@code ENROLL,READ}; empty for none. */
    private static String encode(Set<Purpose> purposes) {
        return purposes.stream().sorted().map(Enum::name).collect(Collectors.joining(","));
    }

    private static Set<Purpose> decode(String value) {
        return value == null || value.isBlank() ? Set.of()
                : Arrays.stream(value.split(",")).map(Purpose::valueOf).collect(Collectors.toUnmodifiableSet());
    }
}
