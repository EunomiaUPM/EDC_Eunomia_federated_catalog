package es.upm.eunomia.catalog.spi;

import org.eclipse.edc.spi.result.Result;

/** The wallet that holds the catalog's credentials, as seen by whoever has to prove them. */
public interface CredentialWallet {

    /** Answers an {@code openid4vp://} request: the wallet sends the presentation straight to the verifier. */
    Result<Void> present(String oid4vpUri);
}
