package es.upm.eunomia.catalog.gnap;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/**
 * The hash that ends an interaction (RFC 9635, section 4.2.3): it proves to the client that the push it received comes
 * from the server its request went to.
 */
public final class InteractionHash {

    /** The method when a client names none. */
    public static final String DEFAULT_METHOD = "sha-256";

    private InteractionHash() {
    }

    /** Whether {@code method} is one of the hash methods served here. */
    public static boolean supports(String method) {
        return algorithm(method) != null;
    }

    /** base64url of the digest over client nonce, server nonce, {@code interact_ref} and grant endpoint, one per line. */
    public static String compute(String method, String clientNonce, String serverNonce, String interactRef, String grantEndpoint) {
        var algorithm = algorithm(method);
        if (algorithm == null) {
            throw new IllegalArgumentException("Unsupported hash method " + method);
        }
        try {
            var input = String.join("\n", clientNonce, serverNonce, interactRef, grantEndpoint);
            var digest = MessageDigest.getInstance(algorithm).digest(input.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String algorithm(String method) {
        return switch (method) {
            case "sha-256", "sha256" -> "SHA-256";
            case "sha-384", "sha384" -> "SHA-384";
            case "sha-512", "sha512" -> "SHA-512";
            default -> null;
        };
    }
}
