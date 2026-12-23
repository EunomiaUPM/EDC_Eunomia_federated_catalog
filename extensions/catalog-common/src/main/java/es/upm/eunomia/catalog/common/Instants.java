package es.upm.eunomia.catalog.common;

import java.time.Instant;

/** Dates where null means "no limit". */
public final class Instants {

    private Instants() {
    }

    /** The earlier of two limits; the other one when either is null. */
    public static Instant earliest(Instant a, Instant b) {
        return a == null ? b : b == null || a.isBefore(b) ? a : b;
    }

    /** Whether {@code limit} has not been reached at {@code now}; a null limit never is. */
    public static boolean pending(Instant limit, Instant now) {
        return limit == null || limit.isAfter(now);
    }
}
