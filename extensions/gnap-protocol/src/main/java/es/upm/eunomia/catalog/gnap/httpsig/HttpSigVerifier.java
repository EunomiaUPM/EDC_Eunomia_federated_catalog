package es.upm.eunomia.catalog.gnap.httpsig;

import es.upm.eunomia.catalog.gnap.jose.Jws;
import org.eclipse.edc.spi.result.Result;

import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Checks the signature of a GNAP request the way ymir does ({@code HttpSig::verify}): the member tagged {@code gnap},
 * no {@code alg} parameter, {@code created} within 30 s, {@code keyid} equal to the certificate thumbprint or the JWK
 * {@code kid}, everything that must be covered covered, and a nonce not seen in the last 5 minutes.
 */
public class HttpSigVerifier {

    static final Duration SKEW = Duration.ofSeconds(30);
    private static final String GNAP_TAG = ";tag=\"gnap\"";

    private final Clock clock;
    private final SeenNonces nonces = new SeenNonces();

    public HttpSigVerifier(Clock clock) {
        this.clock = clock;
    }

    /** Verifies {@code request} against {@code key}; the failure says why without echoing the request. */
    public Result<Void> verify(SignedRequest request, ClientKey key) {
        var inputs = SignatureInput.members(request.header("signature-input"));
        var signatures = SignatureInput.members(request.header("signature"));
        var label = inputs.keySet().stream().filter(l -> inputs.get(l).contains(GNAP_TAG)).findFirst().orElse(null);
        if (label == null || !signatures.containsKey(label)) {
            return Result.failure("no GNAP signature");
        }
        return SignatureInput.parse(inputs.get(label)).compose(input -> {
            var now = clock.instant();
            return checkParameters(input, key, now)
                    .compose(v -> checkCoverage(input, request))
                    .compose(v -> checkDigest(input, request))
                    .compose(v -> key.validAt(now) ? Result.success() : Result.failure("the client certificate is not valid now"))
                    .compose(v -> checkSignature(input, signatures.get(label), request, key))
                    .compose(v -> checkNonce(input, key, now));
        });
    }

    private static Result<Void> checkParameters(SignatureInput input, ClientKey key, Instant now) {
        if (input.parameters().containsKey("alg")) {
            return Result.failure("the alg parameter is not accepted");
        }
        long created;
        try {
            created = Long.parseLong(input.parameters().getOrDefault("created", ""));
        } catch (NumberFormatException e) {
            return Result.failure("created is required");
        }
        if (Duration.between(Instant.ofEpochSecond(created), now).abs().compareTo(SKEW) > 0) {
            return Result.failure("created is out of the accepted window");
        }
        return key.keyId().equals(input.parameters().get("keyid")) ? Result.success()
                : Result.failure("keyid does not match the client key");
    }

    /** A signature that leaves out the URL, the body or the token would let them be swapped. */
    private static Result<Void> checkCoverage(SignatureInput input, SignedRequest request) {
        if (!input.covers(SignatureBase.METHOD) || !input.covers(SignatureBase.TARGET_URI)) {
            return Result.failure("@method and @target-uri must be signed");
        }
        if (request.hasBody() && !input.covers(SignatureBase.CONTENT_DIGEST)) {
            return Result.failure("content-digest must be signed");
        }
        if (request.header(SignatureBase.AUTHORIZATION) != null && !input.covers(SignatureBase.AUTHORIZATION)) {
            return Result.failure("authorization must be signed");
        }
        return Result.success();
    }

    private static Result<Void> checkDigest(SignatureInput input, SignedRequest request) {
        if (!input.covers(SignatureBase.CONTENT_DIGEST)) {
            return Result.success();
        }
        var sent = request.header(SignatureBase.CONTENT_DIGEST);
        return sent != null && List.of(sent.split(",\\s*")).contains(request.expectedDigest()) ? Result.success()
                : Result.failure("content-digest does not match the body");
    }

    private static Result<Void> checkSignature(SignatureInput input, String signature, SignedRequest request, ClientKey key) {
        for (var component : input.components()) {
            if (value(component, request) == null) {
                return Result.failure("signed component %s is missing".formatted(component));
            }
        }
        if (!signature.startsWith(":") || !signature.endsWith(":") || signature.length() < 2) {
            return Result.failure("malformed signature");
        }
        try {
            var base = SignatureBase.of(input.components(), component -> value(component, request), input.value());
            var bytes = Base64.getDecoder().decode(signature.substring(1, signature.length() - 1));
            return Jws.verify(key.algorithm(), key.publicKey(), base, bytes) ? Result.success()
                    : Result.failure("the signature does not verify");
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return Result.failure("the signature does not verify: " + e.getMessage());
        }
    }

    /** Only a valid signature spends its nonce, so nobody can burn another client's. */
    private Result<Void> checkNonce(SignatureInput input, ClientKey key, Instant now) {
        var nonce = input.parameters().get("nonce");
        return nonce == null || nonces.register(key.keyId(), nonce, now) ? Result.success()
                : Result.failure("the signature nonce was used already");
    }

    /** The value of a covered component, null when the request does not have it. */
    private static String value(String component, SignedRequest request) {
        return switch (component) {
            case SignatureBase.METHOD -> request.method().toUpperCase(Locale.ROOT);
            case SignatureBase.TARGET_URI -> request.targetUri();
            default -> component.startsWith("@") ? null : request.header(component);
        };
    }
}
