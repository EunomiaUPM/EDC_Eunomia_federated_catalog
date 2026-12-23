package es.upm.eunomia.catalog.gnap.jose;

import es.upm.eunomia.catalog.common.JsonText;
import jakarta.json.JsonObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.util.Base64;

/** A compact JWS as received: header and payload as JSON, the signing input and the signature bytes. */
public record CompactJwt(JsonObject header, JsonObject payload, byte[] signingInput, byte[] signature) {

    /** Splits and decodes a compact JWS without verifying it; {@link IllegalArgumentException} if it is not one. */
    public static CompactJwt parse(String compact) {
        var parts = compact.strip().split("\\.", -1);
        if (parts.length != 3 || parts[2].isEmpty()) {
            throw new IllegalArgumentException("not a compact JWS");
        }
        return new CompactJwt(json(parts[0]), json(parts[1]),
                (parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII), Base64.getUrlDecoder().decode(parts[2]));
    }

    /** The DID URL of the signing key, null if the header names none. */
    public String kid() {
        return header.getString("kid", null);
    }

    public String alg() {
        return header.getString("alg", null);
    }

    public String typ() {
        return header.getString("typ", null);
    }

    /** Whether {@code key} made the signature with the algorithm of the header. */
    public boolean verifies(PublicKey key) throws GeneralSecurityException {
        return alg() != null && Jws.verify(alg(), key, signingInput, signature);
    }

    private static JsonObject json(String part) {
        return JsonText.object(Base64.getUrlDecoder().decode(part))
                .orElseThrow(() -> new IllegalArgumentException("not a JSON JWS"));
    }
}
