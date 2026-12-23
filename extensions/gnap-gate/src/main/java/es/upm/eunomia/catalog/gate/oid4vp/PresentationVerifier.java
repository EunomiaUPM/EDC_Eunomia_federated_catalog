package es.upm.eunomia.catalog.gate.oid4vp;

import es.upm.eunomia.catalog.common.Instants;
import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.gnap.jose.CompactJwt;
import jakarta.json.JsonObject;
import org.eclipse.edc.spi.result.Result;

import java.security.PublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Checks a wallet's answer: one JWT presentation per credential type asked for, all from one holder and made for this
 * request, each with a credential of that type that {@link CredentialVerifier} accepts. Failures are safe to show to
 * the agent.
 */
public class PresentationVerifier {

    private static final Set<String> TYPES = Set.of("JWT", "vp+jwt", "vp+ld+jwt");

    private final JwtSignatures signatures;
    private final CredentialVerifier credentials;
    private final Clock clock;

    /** {@code trustedIssuers}: the DIDs whose credentials are accepted, asked for each time. */
    public PresentationVerifier(DidResolver dids, StatusListChecker statuses, Supplier<Set<String>> trustedIssuers, Clock clock) {
        this.signatures = new JwtSignatures(dids);
        this.credentials = new CredentialVerifier(signatures, statuses, trustedIssuers, clock);
        this.clock = clock;
    }

    /** What the presentation must answer: the client id and the nonce of the request, and the types it asked for. */
    public record Expectation(String clientId, String nonce, List<String> types) {
    }

    /**
     * A verified answer: the holder, the key it signed with, when its first credential expires (null for never) and
     * the status entries to check again later.
     */
    public record Verified(String holderDid, PublicKey holderKey, Instant expiresAt, List<StatusEntry> statusEntries) {

        /** Both answers as one; they must come from the same holder. */
        private Result<Verified> and(Verified other) {
            if (!holderDid.equals(other.holderDid)) {
                return Result.failure("every presentation must come from the same holder");
            }
            var entries = new ArrayList<>(statusEntries);
            entries.addAll(other.statusEntries);
            return Result.success(new Verified(holderDid, other.holderKey, Instants.earliest(expiresAt, other.expiresAt), List.copyOf(entries)));
        }
    }

    /** Verifies {@code vpToken}, the JSON object with the presentations of each query. */
    public Result<Verified> verify(String vpToken, Expectation expected) {
        var answers = JsonText.object(vpToken).orElse(null);
        if (answers == null) {
            return Result.failure("vp_token is not a JSON object of presentations by query");
        }
        if (!Set.copyOf(expected.types()).equals(answers.keySet())) {
            return Result.failure("vp_token must answer exactly the queries " + expected.types());
        }
        Result<Verified> all = null;
        for (var type : expected.types()) {
            var presentations = JsonText.strings(answers.get(type));
            if (presentations.size() != 1) {
                return Result.failure("query %s needs exactly one presentation".formatted(type));
            }
            var one = presentation(presentations.get(0), expected, type);
            all = all == null ? one : all.compose(before -> one.compose(before::and));
            if (all.failed()) {
                return all;
            }
        }
        return all == null ? Result.failure("no credential type is asked for") : all;
    }

    private Result<Verified> presentation(String compact, Expectation expected, String type) {
        CompactJwt jwt;
        try {
            jwt = CompactJwt.parse(compact);
        } catch (IllegalArgumentException e) {
            return Result.failure("the presentation is not a JWT");
        }
        if (jwt.typ() != null && !TYPES.contains(jwt.typ())) {
            return Result.failure("the presentation has an unexpected typ");
        }
        var key = signatures.signer(jwt);
        if (key.failed()) {
            return Result.failure("the presentation signature does not verify");
        }
        var holder = DidResolver.did(jwt.kid());
        var claims = jwt.payload();
        var document = VcJson.document(claims, "vp");
        return checkRequest(claims, expected)
                .compose(v -> checkHolder(holder, claims, document))
                .compose(v -> credentials(document, holder, type))
                .map(found -> new Verified(holder, key.getContent(), found.expiresAt(), found.statusEntries()));
    }

    /** A presentation made for another verifier or another request is a replay. */
    private Result<Void> checkRequest(JsonObject claims, Expectation expected) {
        if (!JsonText.strings(claims.get("aud")).contains(expected.clientId())) {
            return Result.failure("the presentation is not addressed to this verifier");
        }
        if (!expected.nonce().equals(claims.getString("nonce", null))) {
            return Result.failure("the presentation answers another request");
        }
        return Result.success();
    }

    private Result<Void> checkHolder(String holder, JsonObject claims, JsonObject document) {
        for (var named : Arrays.asList(claims.getString("iss", null), claims.getString("sub", null), VcJson.idOf(document.get("holder")))) {
            if (named != null && !named.equals(holder)) {
                return Result.failure("the presentation names another holder");
            }
        }
        var validity = ValidityPeriod.end(claims, JsonObject.EMPTY_JSON_OBJECT, clock.instant());
        return validity.succeeded() ? Result.success() : Result.failure("the presentation " + validity.getFailureDetail());
    }

    /** Verifies every credential in the presentation, one of which must be of {@code type}. */
    private Result<CredentialVerifier.Verified> credentials(JsonObject document, String holder, String type) {
        var types = new ArrayList<String>();
        var entries = new ArrayList<StatusEntry>();
        Instant expiresAt = null;
        for (var item : VcJson.items(document.get("verifiableCredential"))) {
            var credential = credentials.verify(item, holder);
            if (credential.failed()) {
                return credential;
            }
            types.addAll(credential.getContent().types());
            entries.addAll(credential.getContent().statusEntries());
            expiresAt = Instants.earliest(expiresAt, credential.getContent().expiresAt());
        }
        return types.contains(type) ? Result.success(new CredentialVerifier.Verified(types, expiresAt, entries))
                : Result.failure("no %s credential was presented".formatted(type));
    }
}
