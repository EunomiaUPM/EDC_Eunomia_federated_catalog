package es.upm.eunomia.catalog.registry;

import java.util.List;
import java.util.Optional;

/** The enrollments, shared by every replica; writes are conditional on the version read. */
public interface EnrollmentStore {

    Optional<Enrollment> find(String participantContextId, String did);

    Optional<Enrollment> findByGrant(String grantId);

    List<Enrollment> all(String participantContextId);

    /** Every enrollment not yet {@link Enrollment.State#WITHDRAWN}, of any participant context, for the reconciler. */
    List<Enrollment> pending();

    /** Stores {@code next} if nothing is stored for its key, or replaces {@code current}; empty if it changed meanwhile. */
    Optional<Enrollment> save(Enrollment current, Enrollment next);
}
