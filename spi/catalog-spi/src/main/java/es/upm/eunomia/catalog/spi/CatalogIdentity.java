package es.upm.eunomia.catalog.spi;

import jakarta.json.JsonObject;

/**
 * Who the catalog is towards agents and the authority: the did:jwk of its key and whether its wallet already holds
 * the credentials the authority issues to it. Enrollments and federated reads wait for them.
 */
public interface CatalogIdentity {

    /** The catalog's DID, a did:jwk of its public key. */
    String did();

    /** Whether the wallet holds the catalog and participant credentials, checked at start. */
    boolean onboarded();

    /** The verification method of the key, {@code <did>#0} as for any did:jwk. */
    default String keyId() {
        return did() + "#0";
    }

    /** The public JWK of the key, for the DID document. */
    JsonObject publicJwk();

    /** A compact JWS of {@code claims}, typed {@code typ}, signed RS256 by the catalog's key under {@link #keyId()}. */
    String sign(String typ, JsonObject claims);
}
