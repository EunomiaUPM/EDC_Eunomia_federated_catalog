package es.upm.eunomia.catalog.gnap.httpsig;

import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;
import java.util.Map;

/** Checks a signature the way its receiver does, independently of {@link HttpSigVerifier}. */
public final class SignatureCheck {

    private SignatureCheck() {
    }

    public static boolean verify(PublicKey key, String method, String targetUri, byte[] body, String contentType,
                                 String authorization, String signatureInput, String signature) {
        try {
            if (!signatureInput.startsWith("sig1=") || !signature.startsWith("sig1=:") || !signature.endsWith(":")) {
                return false;
            }
            var values = new java.util.HashMap<>(Map.of("@method", method, "@target-uri", targetUri,
                    "content-digest", contentDigest(body), "content-length", String.valueOf(body.length)));
            values.put("content-type", contentType);
            values.put("authorization", authorization);
            var base = SignatureBase.of(HttpSigSigner.components(body.length != 0, authorization != null), values::get,
                    signatureInput.substring("sig1=".length()));
            var verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(key);
            verifier.update(base);
            return verifier.verify(Base64.getDecoder().decode(signature.substring("sig1=:".length(), signature.length() - 1)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    public static String contentDigest(byte[] body) {
        return SignatureBase.contentDigest(body);
    }
}
