package es.upm.eunomia.catalog.gnap;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Grants of a single replica that are lost on restart; the SQL store replaces it with edc.feature.persistence=postgres. */
public class InMemoryGnapGrantStore implements GnapGrantStore {

    private final Map<String, GnapGrant> grants = new HashMap<>();

    @Override
    public synchronized Optional<GnapGrant> find(String participantContextId, String peerId) {
        return Optional.ofNullable(grants.get(key(participantContextId, peerId)));
    }

    @Override
    public synchronized Optional<GnapGrant> findByCallbackId(String callbackId) {
        return grants.values().stream().filter(g -> Objects.equals(g.callbackId(), callbackId)).findFirst();
    }

    @Override
    public synchronized Optional<GnapGrant> create(GnapGrant grant) {
        var stored = withVersion(grant, 1);
        return grants.putIfAbsent(key(grant.participantContextId(), grant.peerId()), stored) == null ? Optional.of(stored) : Optional.empty();
    }

    @Override
    public synchronized Optional<GnapGrant> update(GnapGrant current, GnapGrant next) {
        var key = key(current.participantContextId(), current.peerId());
        var stored = grants.get(key);
        if (stored == null || stored.version() != current.version()) {
            return Optional.empty();
        }
        var updated = withVersion(next, current.version() + 1);
        grants.put(key, updated);
        return Optional.of(updated);
    }

    @Override
    public synchronized void delete(String participantContextId, String peerId) {
        grants.remove(key(participantContextId, peerId));
    }

    private static String key(String participantContextId, String peerId) {
        return participantContextId + "\n" + peerId;
    }

    static GnapGrant withVersion(GnapGrant g, long version) {
        return new GnapGrant(g.participantContextId(), g.peerId(), g.state(), g.baseUrl(), g.dspBase(), g.gateUrl(),
                g.callbackId(), g.clientNonce(), g.asNonce(), g.continueUri(), g.continueToken(), g.accessToken(),
                g.accessExpiresAt(), g.manageUri(), g.manageToken(), g.manageExpiresAt(), g.error(), g.updatedAt(), version);
    }
}
