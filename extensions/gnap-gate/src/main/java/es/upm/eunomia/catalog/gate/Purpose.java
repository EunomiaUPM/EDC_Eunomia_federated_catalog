package es.upm.eunomia.catalog.gate;

/** What a grant is for. A token covers only what was asked for: one to enroll never reads, and the other way round. */
public enum Purpose {
    /** G1: the agent is listed in the catalog while it holds the grant. */
    ENROLL,
    /** G3: the agent reads the federated catalog. */
    READ
}
