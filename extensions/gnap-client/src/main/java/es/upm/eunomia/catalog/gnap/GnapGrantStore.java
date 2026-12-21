package es.upm.eunomia.catalog.gnap;

import java.util.Optional;

/**
 * Where the grants live. Writes are conditional so that several replicas never run the same grant twice:
 * {@link #create} fails when a grant with that peer exists, {@link #update} when the stored one changed since it was
 * read (its {@code version}).
 */
public interface GnapGrantStore {

    Optional<GnapGrant> find(String participantContextId, String peerId);

    Optional<GnapGrant> findByCallbackId(String callbackId);

    /** Stores a new grant and returns it as stored; empty if there is one already. */
    Optional<GnapGrant> create(GnapGrant grant);

    /** Replaces {@code current} with {@code next} and returns it as stored; empty if the stored grant changed. */
    Optional<GnapGrant> update(GnapGrant current, GnapGrant next);

    void delete(String participantContextId, String peerId);
}
