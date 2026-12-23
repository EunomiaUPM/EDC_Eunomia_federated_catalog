package es.upm.eunomia.catalog.gate.oid4vp;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.gnap.jose.CompactJwt;
import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import org.eclipse.edc.spi.result.Result;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Checks a JWT credential: signed by the issuer it names, which the catalog trusts; issued to who presents it; valid
 * now, and neither revoked nor suspended. Failures are safe to show to the agent.
 */
class CredentialVerifier {

    private static final Set<String> TYPES = Set.of("JWT", "vc+jwt", "vc+ld+json+jwt");
    private static final String ENVELOPED = "data:application/vc+jwt,";
    private static final Set<String> STATUS_PURPOSES = Set.of(StatusEntry.REVOCATION, StatusEntry.SUSPENSION);

    private final JwtSignatures signatures;
    private final StatusListChecker statuses;
    private final Supplier<Set<String>> trustedIssuers;
    private final Clock clock;

    CredentialVerifier(JwtSignatures signatures, StatusListChecker statuses, Supplier<Set<String>> trustedIssuers, Clock clock) {
        this.signatures = signatures;
        this.statuses = statuses;
        this.trustedIssuers = trustedIssuers;
        this.clock = clock;
    }

    /** What matters of a verified credential: its types, when it expires (null for never) and where its status is. */
    record Verified(List<String> types, Instant expiresAt, List<StatusEntry> statusEntries) {
    }

    /** Verifies {@code credential}, a JWT or an enveloped one, as presented by {@code holder}. */
    Result<Verified> verify(JsonValue credential, String holder) {
        return parse(credential).compose(jwt -> {
            var claims = jwt.payload();
            var document = VcJson.document(claims, "vc");
            var issuer = DidResolver.did(jwt.kid());
            return checkIssuer(issuer, claims, document)
                    .compose(v -> checkId(claims, document))
                    .compose(v -> checkSubject(holder, claims, document))
                    .compose(v -> ValidityPeriod.end(claims, document, clock.instant()).recover(f -> Result.failure("a credential " + f.getFailureDetail())))
                    .compose(end -> statusEntries(issuer, document)
                            .map(entries -> new Verified(JsonText.strings(document.get("type")), end, entries)));
        });
    }

    private Result<CompactJwt> parse(JsonValue credential) {
        var text = VcJson.idOf(credential);
        if (text == null) {
            return Result.failure("a credential is neither a JWT nor an enveloped one");
        }
        CompactJwt jwt;
        try {
            jwt = CompactJwt.parse(text.startsWith(ENVELOPED) ? text.substring(ENVELOPED.length()) : text);
        } catch (IllegalArgumentException e) {
            return Result.failure("a credential is not a JWT");
        }
        if (jwt.typ() != null && !TYPES.contains(jwt.typ())) {
            return Result.failure("a credential has an unexpected typ");
        }
        return signatures.signer(jwt).succeeded() ? Result.success(jwt) : Result.failure("a credential signature does not verify");
    }

    private Result<Void> checkIssuer(String issuer, JsonObject claims, JsonObject document) {
        if (!issuer.equals(VcJson.idOf(document.get("issuer"))) || claims.containsKey("iss") && !issuer.equals(claims.getString("iss", ""))) {
            return Result.failure("a credential names another issuer than its signer");
        }
        return trustedIssuers.get().contains(issuer) ? Result.success()
                : Result.failure("a credential comes from an issuer this catalog does not trust");
    }

    private static Result<Void> checkId(JsonObject claims, JsonObject document) {
        var jti = claims.getString("jti", null);
        var id = document.getString("id", null);
        return jti == null || id == null || jti.equals(id) ? Result.success()
                : Result.failure("a credential has a jti other than its id");
    }

    private static Result<Void> checkSubject(String holder, JsonObject claims, JsonObject document) {
        var issuedToHolder = VcJson.items(document.get("credentialSubject")).stream().anyMatch(s -> holder.equals(VcJson.idOf(s)));
        return issuedToHolder && (!claims.containsKey("sub") || holder.equals(claims.getString("sub", ""))) ? Result.success()
                : Result.failure("a credential was issued to another holder");
    }

    /** The status entries of the credential, all of them good now. As in ymir, other status methods are not checked. */
    private Result<List<StatusEntry>> statusEntries(String issuer, JsonObject document) {
        var entries = new ArrayList<StatusEntry>();
        for (var item : VcJson.items(document.get("credentialStatus"))) {
            if (!(item instanceof JsonObject status) || !"BitstringStatusListEntry".equals(status.getString("type", null))
                    || !STATUS_PURPOSES.contains(status.getString("statusPurpose", ""))) {
                continue;
            }
            long index;
            try {
                index = index(status.get("statusListIndex"));
            } catch (NumberFormatException e) {
                return Result.failure("a credential has an unreadable statusListIndex");
            }
            var entry = new StatusEntry(issuer, status.getString("statusPurpose"), status.getString("statusListCredential", ""), index);
            var checked = statuses.check(entry);
            if (!checked.valid()) {
                return Result.failure("a credential is " + checked.detail());
            }
            entries.add(entry);
        }
        return Result.success(List.copyOf(entries));
    }

    /** The index, which the specification writes as text and some issuers as a number. */
    private static long index(JsonValue value) {
        return value instanceof JsonNumber number ? number.longValue()
                : Long.parseLong(value instanceof JsonString text ? text.getString() : "");
    }
}
