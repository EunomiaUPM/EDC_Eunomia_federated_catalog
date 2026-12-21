package es.upm.eunomia.catalog.gnap;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * HTTP Message Signatures (RFC 9421) as ymir builds and checks them for GNAP ({@code ymir_crypto::HttpSig}):
 * label {@code sig1}, components {@code "@method" "@target-uri" "content-digest" "content-length" "content-type"}
 * plus {@code "authorization"} when the request bears one, parameters {@code created}, {@code keyid} (certificate
 * thumbprint), {@code nonce}, {@code alg} and {@code tag="gnap"}, base64url values without padding. The receiver
 * rebuilds the base with its own endpoint URL, so {@code targetUri} must be the exact URL the request goes to.
 */
public class HttpSigSigner {

    public static final String CONTENT_TYPE = "application/json";
    static final String ALG = "RS256";
    private static final Base64.Encoder B64URL = Base64.getUrlEncoder().withoutPadding();
    private static final String NONCE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final GnapIdentity identity;
    private final Clock clock;
    private final Supplier<String> nonces;

    public HttpSigSigner(GnapIdentity identity) {
        this(identity, Clock.systemUTC(), HttpSigSigner::randomNonce);
    }

    HttpSigSigner(GnapIdentity identity, Clock clock, Supplier<String> nonces) {
        this.identity = identity;
        this.clock = clock;
        this.nonces = nonces;
    }

    public GnapIdentity identity() {
        return identity;
    }

    /**
     * The headers to add to a request with this body (empty for none) and content type {@value #CONTENT_TYPE}:
     * content-digest, signature-input and signature. The request must also send {@code content-type} and
     * {@code content-length} with the signed values, and {@code authorization} when given.
     */
    public Map<String, String> sign(String method, String targetUri, byte[] body, String authorization) {
        var digest = contentDigest(body);
        var params = signatureParams(authorization != null, clock.instant().getEpochSecond(), identity.thumbprint(), nonces.get());
        var base = signatureBase(method, targetUri, digest, body.length, CONTENT_TYPE, authorization, params);
        try {
            var signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(identity.privateKey());
            signer.update(base.getBytes(StandardCharsets.UTF_8));
            var headers = new LinkedHashMap<String, String>();
            headers.put("content-digest", digest);
            headers.put("signature-input", "sig1=" + params);
            headers.put("signature", "sig1=:" + B64URL.encodeToString(signer.sign()) + ":");
            return headers;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to sign the GNAP request: " + e.getMessage(), e);
        }
    }

    static String contentDigest(byte[] body) {
        try {
            return "sha-256=:" + B64URL.encodeToString(MessageDigest.getInstance("SHA-256").digest(body)) + ":";
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String signatureParams(boolean withAuthorization, long created, String keyId, String nonce) {
        var components = new ArrayList<>(List.of("@method", "@target-uri", "content-digest", "content-length", "content-type"));
        if (withAuthorization) {
            components.add("authorization");
        }
        var list = components.stream().map(c -> "\"" + c + "\"").collect(Collectors.joining(" "));
        return "(%s);created=%d;keyid=\"%s\";nonce=\"%s\";alg=\"%s\";tag=\"gnap\"".formatted(list, created, keyId, nonce, ALG);
    }

    static String signatureBase(String method, String targetUri, String contentDigest, int contentLength,
                                String contentType, String authorization, String signatureParams) {
        var lines = new ArrayList<String>();
        lines.add("\"@method\": " + method.toUpperCase());
        lines.add("\"@target-uri\": " + targetUri);
        lines.add("\"content-digest\": " + contentDigest);
        lines.add("\"content-length\": " + contentLength);
        lines.add("\"content-type\": " + contentType);
        if (authorization != null) {
            lines.add("\"authorization\": " + authorization);
        }
        lines.add("\"@signature-params\": " + signatureParams);
        return String.join("\n", lines);
    }

    /** Checks a signature the way the receiver does (tests and diagnostics; the catalog never receives GNAP). */
    static boolean verify(PublicKey key, String method, String targetUri, byte[] body, String contentType,
                          String authorization, String signatureInput, String signature) {
        try {
            if (!signatureInput.startsWith("sig1=") || !signature.startsWith("sig1=:") || !signature.endsWith(":")) {
                return false;
            }
            var params = signatureInput.substring("sig1=".length());
            var base = signatureBase(method, targetUri, contentDigest(body), body.length, contentType, authorization, params);
            var verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(key);
            verifier.update(base.getBytes(StandardCharsets.UTF_8));
            return verifier.verify(Base64.getUrlDecoder().decode(signature.substring("sig1=:".length(), signature.length() - 1)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    static String randomNonce() {
        var nonce = new StringBuilder(32);
        for (int i = 0; i < 32; i++) {
            nonce.append(NONCE_CHARS.charAt(RANDOM.nextInt(NONCE_CHARS.length())));
        }
        return nonce.toString();
    }
}
