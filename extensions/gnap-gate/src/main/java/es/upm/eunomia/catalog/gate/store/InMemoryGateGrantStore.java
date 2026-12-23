package es.upm.eunomia.catalog.gate.store;

import es.upm.eunomia.catalog.common.store.InMemoryVersionedStore;
import es.upm.eunomia.catalog.gate.GateGrant;
import es.upm.eunomia.catalog.gate.GateGrantStore;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Grants of a single replica, lost on restart. */
public class InMemoryGateGrantStore extends InMemoryVersionedStore<GateGrant> implements GateGrantStore {

    public InMemoryGateGrantStore() {
        super(GateGrant::id);
    }

    @Override
    public Optional<GateGrant> find(String id) {
        return byKey(id);
    }

    @Override
    public Optional<GateGrant> findByContinueId(String continueId) {
        return by(grant -> grant.continuation().id(), continueId);
    }

    @Override
    public Optional<GateGrant> findByVerificationState(String state) {
        return by(grant -> grant.interaction().verificationState(), state);
    }

    @Override
    public Optional<GateGrant> findByManageId(String manageId) {
        return by(grant -> grant.tokens().manageId(), manageId);
    }

    @Override
    public Optional<GateGrant> findByAccessTokenHash(String hash) {
        return by(grant -> grant.tokens().accessHash(), hash);
    }

    @Override
    public List<GateGrant> active() {
        return matching(GateGrant::active);
    }

    @Override
    public List<GateGrant> activeOf(String participantContextId, String holderDid) {
        return matching(grant -> grant.active() && participantContextId.equals(grant.participantContextId())
                && holderDid.equals(grant.holder().did()));
    }

    @Override
    public List<GateGrant> latest(String participantContextId, int limit) {
        return matching(grant -> participantContextId.equals(grant.participantContextId())).stream()
                .sorted(Comparator.comparing(GateGrant::createdAt).reversed())
                .limit(limit)
                .toList();
    }

    private Optional<GateGrant> by(Function<GateGrant, String> field, String value) {
        return value == null ? Optional.empty() : firstMatching(grant -> value.equals(field.apply(grant)));
    }
}
