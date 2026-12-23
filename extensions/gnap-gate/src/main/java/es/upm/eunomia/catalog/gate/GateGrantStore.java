package es.upm.eunomia.catalog.gate;

import java.util.List;
import java.util.Optional;

/** The gate's grants, shared by every replica; a write names the version it read and loses if another came first. */
public interface GateGrantStore {

    Optional<GateGrant> find(String id);

    Optional<GateGrant> findByContinueId(String continueId);

    Optional<GateGrant> findByVerificationState(String state);

    Optional<GateGrant> findByManageId(String manageId);

    Optional<GateGrant> findByAccessTokenHash(String hash);

    /** The {@link GateGrant#active() active} grants, whose credentials have to be checked again. */
    List<GateGrant> active();

    /** The active grants of one agent. */
    List<GateGrant> activeOf(String participantContextId, String holderDid);

    /** The latest {@code limit} grants, newest first, whatever their state. */
    List<GateGrant> latest(String participantContextId, int limit);

    /** Stores a new grant ({@code current} null) or replaces {@code current}; empty if it changed meanwhile. */
    Optional<GateGrant> save(GateGrant current, GateGrant next);
}
