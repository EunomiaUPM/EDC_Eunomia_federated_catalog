package es.upm.eunomia.catalog.common.store;

import org.eclipse.edc.spi.persistence.EdcPersistenceException;
import org.eclipse.edc.sql.QueryExecutor;
import org.eclipse.edc.transaction.datasource.spi.DataSourceRegistry;
import org.eclipse.edc.transaction.spi.TransactionContext;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Records in one PostgreSQL table, shared by every replica. Subclasses describe the table and map rows; reads and
 * conditional writes are here. EDC 1.0 creates no schemas and its migration image knows nothing of these tables, so
 * {@link #createSchema()} creates them if missing.
 */
public abstract class SqlVersionedStore<T extends Versioned<T>> {

    private final DataSourceRegistry dataSources;
    private final String dataSourceName;
    private final TransactionContext transactions;
    private final QueryExecutor queries;
    private final SqlTable table;

    protected SqlVersionedStore(DataSourceRegistry dataSources, String dataSourceName, TransactionContext transactions,
                                QueryExecutor queries, SqlTable table) {
        this.dataSources = dataSources;
        this.dataSourceName = dataSourceName;
        this.transactions = transactions;
        this.queries = queries;
        this.table = table;
    }

    /** The values of a record, in the order of the table's columns. */
    protected abstract List<Object> values(T value);

    /** The record in the current row. */
    protected abstract T map(ResultSet row) throws SQLException;

    /** Creates table and indexes if missing. Call it from {@code start()}: the datasources do not exist before. */
    public void createSchema() {
        execute(table.ddl());
    }

    /** Stores a new record ({@code current} null) or replaces {@code current}; empty if it changed meanwhile. */
    public Optional<T> save(T current, T next) {
        var stored = next.withVersion(current == null ? 1 : current.version() + 1);
        var changed = current == null ? insert(stored) : update(current, stored);
        return changed == 1 ? Optional.of(stored) : Optional.empty();
    }

    /** The records where {@code condition} holds; it may end with an {@code ORDER BY} or a {@code LIMIT}. */
    protected List<T> select(String condition, Object... arguments) {
        var sql = "SELECT %s FROM %s WHERE %s".formatted(String.join(", ", table.columns()), table.name(), condition);
        return inConnection(connection -> {
            try (var rows = queries.query(connection, false, this::map, sql, arguments)) {
                return rows.toList();
            }
        });
    }

    protected Optional<T> selectFirst(String condition, Object... arguments) {
        return select(condition, arguments).stream().findFirst();
    }

    protected void delete(String condition, Object... arguments) {
        execute("DELETE FROM %s WHERE %s".formatted(table.name(), condition), arguments);
    }

    private int insert(T record) {
        var placeholders = String.join(", ", Collections.nCopies(table.columns().size(), "?"));
        return execute("INSERT INTO %s (%s) VALUES (%s) ON CONFLICT DO NOTHING"
                .formatted(table.name(), String.join(", ", table.columns()), placeholders), values(record).toArray());
    }

    /** Sets every column but the key, provided the row still has the version of {@code current}. */
    private int update(T current, T next) {
        var keys = table.keyColumns().size();
        var assignments = table.columns().stream().skip(keys).map(c -> c + " = ?").collect(Collectors.joining(", "));
        var condition = table.keyColumns().stream().map(c -> c + " = ? AND ").collect(Collectors.joining());
        var arguments = new ArrayList<>(values(next).subList(keys, table.columns().size()));
        arguments.addAll(values(current).subList(0, keys));
        arguments.add(current.version());
        return execute("UPDATE %s SET %s WHERE %sversion = ?".formatted(table.name(), assignments, condition), arguments.toArray());
    }

    private int execute(String sql, Object... arguments) {
        return inConnection(connection -> queries.execute(connection, sql, arguments));
    }

    /** Runs {@code work} on a connection of the current transaction, or of its own if there is none. */
    private <R> R inConnection(SqlWork<R> work) {
        return transactions.execute(() -> {
            try (var connection = connection()) {
                return work.apply(connection);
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

    /** A row's values, nulls included (unlike {@link List#of}). */
    protected static List<Object> row(Object... values) {
        return Collections.unmodifiableList(Arrays.asList(values));
    }

    protected static Long millis(Instant instant) {
        return instant == null ? null : instant.toEpochMilli();
    }

    protected static Instant instant(ResultSet row, String column) throws SQLException {
        var value = row.getLong(column);
        return row.wasNull() ? null : Instant.ofEpochMilli(value);
    }

    @FunctionalInterface
    private interface SqlWork<R> {
        R apply(Connection connection) throws SQLException;
    }
}
