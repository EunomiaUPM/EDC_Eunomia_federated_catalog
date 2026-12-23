package es.upm.eunomia.catalog.gnap;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * The catalog's identity towards Heimdall and the agents: an RSA key, a certificate over it and the did:jwk of its
 * public key, the same three things a ds-protocol agent holds (VAULT_APP_PRIV_KEY, VAULT_APP_CERT and its wallet
 * DID). GNAP requests carry the certificate and are signed with the key; the wallet presents credentials under the
 * DID.
 */
public record GnapIdentity(PrivateKey privateKey, X509Certificate certificate, String did) {

    private static final Base64.Encoder B64URL = Base64.getUrlEncoder().withoutPadding();

    /** Reads a PKCS#8 RSA key and the certificate over it; the DID follows from the certificate's key. */
    public static GnapIdentity fromPem(String privateKeyPem, String certificatePem) {
        try {
            var key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pemBody(privateKeyPem, "PRIVATE KEY")));
            var certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(pemBody(certificatePem, "CERTIFICATE")));
            if (!(certificate.getPublicKey() instanceof RSAPublicKey publicKey)) {
                throw new IllegalArgumentException("The certificate does not hold an RSA key");
            }
            return new GnapIdentity(key, certificate, didJwk(publicKey));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Invalid GNAP key or certificate: " + e.getMessage(), e);
        }
    }

    /**
     * did:jwk of an RSA key as the Fafnir wallet builds it: the public JWK with its members in alphabetical order
     * and no blanks, base64url without padding.
     */
    public static String didJwk(RSAPublicKey key) {
        var jwk = "{\"e\":\"%s\",\"kty\":\"RSA\",\"n\":\"%s\"}".formatted(unsigned(key.getPublicExponent()), unsigned(key.getModulus()));
        return "did:jwk:" + B64URL.encodeToString(jwk.getBytes(StandardCharsets.UTF_8));
    }

    /** The certificate as GNAP clients send it: base64 DER, PEM armour and line breaks removed. */
    public String certificateBase64() {
        return Base64.getEncoder().encodeToString(der());
    }

    /** The httpsig keyid of this client: base64url SHA-256 of the certificate DER. */
    public String thumbprint() {
        return thumbprint(certificate);
    }

    /** The httpsig keyid of a client that authenticates with {@code certificate}. */
    public static String thumbprint(X509Certificate certificate) {
        try {
            return B64URL.encodeToString(MessageDigest.getInstance("SHA-256").digest(der(certificate)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private byte[] der() {
        return der(certificate);
    }

    private static byte[] der(X509Certificate certificate) {
        try {
            return certificate.getEncoded();
        } catch (CertificateEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String unsigned(BigInteger value) {
        var bytes = value.toByteArray();
        if (bytes.length > 1 && bytes[0] == 0) {
            bytes = Arrays.copyOfRange(bytes, 1, bytes.length);
        }
        return B64URL.encodeToString(bytes);
    }

    private static byte[] pemBody(String pem, String type) {
        if (pem == null || !pem.contains("-----BEGIN " + type + "-----")) {
            throw new IllegalArgumentException("Expected a PEM " + type);
        }
        var body = pem.substring(pem.indexOf("-----BEGIN " + type + "-----") + ("-----BEGIN " + type + "-----").length(),
                pem.indexOf("-----END " + type + "-----"));
        return Base64.getMimeDecoder().decode(body);
    }
}
