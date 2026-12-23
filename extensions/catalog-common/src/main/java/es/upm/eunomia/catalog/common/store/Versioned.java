package es.upm.eunomia.catalog.common.store;

/** An immutable record that knows which stored version it is. */
public interface Versioned<T extends Versioned<T>> {

    /** The version as stored, from 1; 0 for a record not stored yet. */
    long version();

    /** The same record as version {@code version}; only stores call this. */
    T withVersion(long version);
}
