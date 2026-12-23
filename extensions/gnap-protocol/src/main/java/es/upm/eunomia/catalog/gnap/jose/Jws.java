package es.upm.eunomia.catalog.gnap.jose;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jose.jwk.RSAKey;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;

/**
 * The signature algorithms GNAP and OID4VP peers use here (RS256/384/512, ES256 with raw r‖s, EdDSA over Ed25519),
 * on JDK keys: one place for HTTP message signatures and JWTs. EdDSA goes through the JDK, not through nimbus, which
 * would need Tink.
 */
public final class Jws {

    /** The JWS algorithms {@link #verify} knows, as a verifier announces them. */
    public static final List<String> ALGORITHMS = List.of("RS256", "RS384", "RS512", "ES256", "EdDSA");

    private static final Base64.Encoder B64URL = Base64.getUrlEncoder().withoutPadding();

    private Jws() {
    }

    /** The JDK public key of a JWK: RSA, EC or Ed25519. */
    public static PublicKey publicKey(JWK jwk) throws GeneralSecurityException {
        try {
            if (jwk instanceof RSAKey rsa) {
                return rsa.toPublicKey();
            }
            if (jwk instanceof ECKey ec) {
                return ec.toPublicKey();
            }
        } catch (JOSEException e) {
            throw new GeneralSecurityException(e.getMessage(), e);
        }
        if (jwk instanceof OctetKeyPair okp && "Ed25519".equals(okp.getCurve().getName())) {
            var raw = okp.getX().decode();
            var prefix = new byte[]{0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00};
            var encoded = new byte[prefix.length + raw.length];
            System.arraycopy(prefix, 0, encoded, 0, prefix.length);
            System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
            return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(encoded));
        }
        throw new GeneralSecurityException("unsupported key type " + jwk.getKeyType());
    }

    /** The algorithm a key signs with when none is named. */
    public static String defaultAlgorithm(PublicKey key) {
        return switch (key.getAlgorithm()) {
            case "RSA" -> "RS256";
            case "EC" -> "ES256";
            case "Ed25519", "EdDSA" -> "EdDSA";
            default -> key.getAlgorithm();
        };
    }

    /** Whether {@code signature} over {@code input} was made by {@code key} with the JWS algorithm {@code algorithm}. */
    public static boolean verify(String algorithm, PublicKey key, byte[] input, byte[] signature) throws GeneralSecurityException {
        var verifier = instance(algorithm);
        verifier.initVerify(key);
        verifier.update(input);
        return verifier.verify(signature);
    }

    /** A compact JWS over {@code header} and {@code payload} (JSON text), signed RS256 with an RSA key. */
    public static String signRs256(PrivateKey key, String header, String payload) {
        var input = B64URL.encodeToString(header.getBytes(StandardCharsets.UTF_8)) + "."
                + B64URL.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        try {
            var signer = instance("RS256");
            signer.initSign(key);
            signer.update(input.getBytes(StandardCharsets.US_ASCII));
            return input + "." + B64URL.encodeToString(signer.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to sign: " + e.getMessage(), e);
        }
    }

    private static Signature instance(String algorithm) throws GeneralSecurityException {
        return switch (algorithm) {
            case "RS256" -> Signature.getInstance("SHA256withRSA");
            case "RS384" -> Signature.getInstance("SHA384withRSA");
            case "RS512" -> Signature.getInstance("SHA512withRSA");
            case "ES256" -> Signature.getInstance("SHA256withECDSAinP1363Format");
            case "EdDSA", "Ed25519" -> Signature.getInstance("Ed25519");
            default -> throw new GeneralSecurityException("unsupported algorithm " + algorithm);
        };
    }
}
