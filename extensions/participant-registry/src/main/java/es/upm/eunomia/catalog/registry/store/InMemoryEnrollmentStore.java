package es.upm.eunomia.catalog.registry.store;

import es.upm.eunomia.catalog.common.store.InMemoryVersionedStore;
import es.upm.eunomia.catalog.registry.Enrollment;
import es.upm.eunomia.catalog.registry.EnrollmentStore;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Enrollments of a single replica, lost on restart. */
public class InMemoryEnrollmentStore extends InMemoryVersionedStore<Enrollment> implements EnrollmentStore {

    public InMemoryEnrollmentStore() {
        super(enrollment -> List.of(enrollment.participantContextId(), enrollment.did()));
    }

    @Override
    public Optional<Enrollment> find(String participantContextId, String did) {
        return byKey(List.of(participantContextId, did));
    }

    @Override
    public Optional<Enrollment> findByGrant(String grantId) {
        return firstMatching(enrollment -> enrollment.consent().grantId().equals(grantId));
    }

    @Override
    public List<Enrollment> all(String participantContextId) {
        return matching(enrollment -> enrollment.participantContextId().equals(participantContextId)).stream()
                .sorted(Comparator.comparing(Enrollment::did))
                .toList();
    }

    @Override
    public List<Enrollment> pending() {
        return matching(enrollment -> enrollment.state() != Enrollment.State.WITHDRAWN);
    }
}
