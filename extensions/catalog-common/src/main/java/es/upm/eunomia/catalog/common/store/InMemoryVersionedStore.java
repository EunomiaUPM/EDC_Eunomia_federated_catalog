package es.upm.eunomia.catalog.common.store;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/** Records of a single replica, lost on restart, with the write rules of {@link SqlVersionedStore}. */
public abstract class InMemoryVersionedStore<T extends Versioned<T>> {

    private final Map<Object, T> records = new HashMap<>();
    private final Function<T, Object> key;

    /** {@code key}: what identifies a record, with {@code equals}. */
    protected InMemoryVersionedStore(Function<T, Object> key) {
        this.key = key;
    }

    /** Stores a new record ({@code current} null) or replaces {@code current}; empty if it changed meanwhile. */
    public synchronized Optional<T> save(T current, T next) {
        var stored = records.get(key.apply(next));
        if (current == null ? stored != null : stored == null || stored.version() != current.version()) {
            return Optional.empty();
        }
        var saved = next.withVersion(stored == null ? 1 : stored.version() + 1);
        records.put(key.apply(next), saved);
        return Optional.of(saved);
    }

    protected synchronized Optional<T> byKey(Object key) {
        return Optional.ofNullable(records.get(key));
    }

    protected synchronized List<T> matching(Predicate<T> condition) {
        return records.values().stream().filter(condition).toList();
    }

    protected Optional<T> firstMatching(Predicate<T> condition) {
        return matching(condition).stream().findFirst();
    }

    protected synchronized void remove(Object key) {
        records.remove(key);
    }
}
