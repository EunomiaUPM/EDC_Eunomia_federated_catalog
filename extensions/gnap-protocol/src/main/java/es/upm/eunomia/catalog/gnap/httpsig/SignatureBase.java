package es.upm.eunomia.catalog.gnap.httpsig;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The bytes a message signature covers (RFC 9421, section 2.5), built alike by signer and verifier. */
final class SignatureBase {

    static final String METHOD = "@method";
    static final String TARGET_URI = "@target-uri";
    static final String CONTENT_DIGEST = "content-digest";
    static final String CONTENT_LENGTH = "content-length";
    static final String CONTENT_TYPE = "content-type";
    static final String AUTHORIZATION = "authorization";

    private SignatureBase() {
    }

    /** One line per component with its value, then the signature parameters as they are sent. */
    static byte[] of(List<String> components, Function<String, String> values, String signatureParams) {
        var lines = components.stream()
                .map(component -> "\"%s\": %s\n".formatted(component, values.apply(component)))
                .collect(Collectors.joining());
        return (lines + "\"@signature-params\": " + signatureParams).getBytes(StandardCharsets.UTF_8);
    }

    /** The {@code Content-Digest} of a body (RFC 9530). */
    static String contentDigest(byte[] body) {
        try {
            return "sha-256=:" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(body)) + ":";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
