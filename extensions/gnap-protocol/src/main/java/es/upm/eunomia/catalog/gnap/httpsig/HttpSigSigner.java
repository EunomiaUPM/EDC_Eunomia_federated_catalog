package es.upm.eunomia.catalog.gnap.httpsig;

import es.upm.eunomia.catalog.gnap.GnapIdentity;

import java.security.GeneralSecurityException;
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

/** Signs the catalog's GNAP requests with the key of its {@link GnapIdentity}. */
public class HttpSigSigner {

    public static final String CONTENT_TYPE = "application/json";
    private static final String NONCE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int NONCE_LENGTH = 32;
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
        var components = components(body.length != 0, authorization != null);
        var params = signatureParams(components, clock.instant().getEpochSecond(), identity.thumbprint(), nonces.get());
        var base = SignatureBase.of(components, component -> switch (component) {
            case SignatureBase.METHOD -> method.toUpperCase();
            case SignatureBase.TARGET_URI -> targetUri;
            case SignatureBase.CONTENT_DIGEST -> SignatureBase.contentDigest(body);
            case SignatureBase.CONTENT_LENGTH -> String.valueOf(body.length);
            case SignatureBase.CONTENT_TYPE -> CONTENT_TYPE;
            default -> authorization;
        }, params);

        var headers = new LinkedHashMap<String, String>();
        if (body.length != 0) {
            headers.put(SignatureBase.CONTENT_DIGEST, SignatureBase.contentDigest(body));
        }
        headers.put("signature-input", "sig1=" + params);
        headers.put("signature", "sig1=:" + Base64.getEncoder().encodeToString(sign(base)) + ":");
        return headers;
    }

    private byte[] sign(byte[] base) {
        try {
            var signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(identity.privateKey());
            signer.update(base);
            return signer.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to sign the GNAP request: " + e.getMessage(), e);
        }
    }

    /** What is signed: content fields only for a body, {@code authorization} only when sent. */
    static List<String> components(boolean withBody, boolean withAuthorization) {
        var components = new ArrayList<>(List.of(SignatureBase.METHOD, SignatureBase.TARGET_URI));
        if (withBody) {
            components.addAll(List.of(SignatureBase.CONTENT_DIGEST, SignatureBase.CONTENT_LENGTH, SignatureBase.CONTENT_TYPE));
        }
        if (withAuthorization) {
            components.add(SignatureBase.AUTHORIZATION);
        }
        return components;
    }

    static String signatureParams(List<String> components, long created, String keyId, String nonce) {
        var list = components.stream().map(c -> "\"" + c + "\"").collect(Collectors.joining(" "));
        return "(%s);created=%d;keyid=\"%s\";nonce=\"%s\";tag=\"gnap\"".formatted(list, created, keyId, nonce);
    }

    static String randomNonce() {
        return RANDOM.ints(NONCE_LENGTH, 0, NONCE_CHARS.length())
                .mapToObj(i -> String.valueOf(NONCE_CHARS.charAt(i)))
                .collect(Collectors.joining());
    }
}
