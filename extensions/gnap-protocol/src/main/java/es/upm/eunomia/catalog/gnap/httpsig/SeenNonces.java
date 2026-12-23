package es.upm.eunomia.catalog.gnap.httpsig;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The signature nonces of the last minutes, in this replica: a captured request cannot be sent again. */
final class SeenNonces {

    /** Far beyond the window in which a signature is accepted at all. */
    static final Duration TTL = Duration.ofMinutes(5);

    private final Map<String, Instant> seen = new ConcurrentHashMap<>();

    /** Remembers {@code nonce} for the key; false if it was used already. */
    boolean register(String keyId, String nonce, Instant now) {
        seen.values().removeIf(at -> at.isBefore(now.minus(TTL)));
        return seen.putIfAbsent(keyId + "\n" + nonce, now) == null;
    }
}
