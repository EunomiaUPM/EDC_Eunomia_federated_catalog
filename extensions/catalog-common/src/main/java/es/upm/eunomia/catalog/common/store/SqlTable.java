package es.upm.eunomia.catalog.common.store;

import java.util.List;

/**
 * A table of versioned records. {@code columns} starts with the {@code keyColumns} and ends with {@code version};
 * {@code ddl} creates it if missing.
 */
public record SqlTable(String name, List<String> keyColumns, List<String> columns, String ddl) {

    public SqlTable {
        if (!columns.subList(0, keyColumns.size()).equals(keyColumns) || !"version".equals(columns.get(columns.size() - 1))) {
            throw new IllegalArgumentException("The columns of %s must start with its key and end with version".formatted(name));
        }
    }
}
