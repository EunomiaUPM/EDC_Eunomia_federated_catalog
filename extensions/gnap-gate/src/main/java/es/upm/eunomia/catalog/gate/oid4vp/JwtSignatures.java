package es.upm.eunomia.catalog.gate.oid4vp;

import es.upm.eunomia.catalog.gnap.jose.CompactJwt;
import org.eclipse.edc.spi.result.Result;

import java.security.GeneralSecurityException;
import java.security.PublicKey;

/** Checks that a JWT was signed by the DID its {@code kid} names. */
class JwtSignatures {

    private final DidResolver dids;

    JwtSignatures(DidResolver dids) {
        this.dids = dids;
    }

    /** The key that signed {@code jwt}; the signer's DID is that of {@link CompactJwt#kid()}. */
    Result<PublicKey> signer(CompactJwt jwt) {
        if (jwt.alg() == null || "none".equals(jwt.alg())) {
            return Result.failure("unsigned");
        }
        return dids.key(jwt.kid()).compose(key -> {
            try {
                return jwt.verifies(key) ? Result.success(key) : Result.failure("bad signature");
            } catch (GeneralSecurityException e) {
                return Result.failure(e.getMessage());
            }
        });
    }
}
