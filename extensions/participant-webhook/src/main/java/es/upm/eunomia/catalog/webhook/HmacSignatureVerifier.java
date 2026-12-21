package es.upm.eunomia.catalog.webhook;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Checks the {@code X-Hub-Signature-256} header Heimdall sends: {@code sha256=<hex HMAC-SHA256 of the raw body>}.
 * The secret is read on every call, so a rotated secret in the vault applies without a restart.
 */
public class HmacSignatureVerifier {

    public static final String HEADER = "X-Hub-Signature-256";
    private static final String PREFIX = "sha256=";
    private static final String ALGORITHM = "HmacSHA256";

    private final Supplier<String> secret;

    public HmacSignatureVerifier(Supplier<String> secret) {
        this.secret = secret;
    }

    /**
     * Whether the shared secret can be read; without it no request is accepted.
     */
    public boolean hasSecret() {
        var value = secret.get();
        return value != null && !value.isEmpty();
    }

    /**
     * Whether {@code header} is the signature of {@code body}, compared in constant time.
     */
    public boolean verify(byte[] body, String header) {
        var key = secret.get();
        if (key == null || key.isEmpty() || header == null || !header.startsWith(PREFIX)) {
            return false;
        }
        byte[] received;
        try {
            received = HexFormat.of().parseHex(header.substring(PREFIX.length()).trim().toLowerCase());
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(sign(key, body), received);
    }

    /**
     * The header value Heimdall would send for {@code body}.
     */
    public static String signatureOf(String secret, byte[] body) {
        return PREFIX + HexFormat.of().formatHex(sign(secret, body));
    }

    private static byte[] sign(String secret, byte[] body) {
        try {
            var mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return mac.doFinal(body);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }
}
