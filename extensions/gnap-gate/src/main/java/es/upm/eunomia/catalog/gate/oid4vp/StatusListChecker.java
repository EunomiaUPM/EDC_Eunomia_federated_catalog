package es.upm.eunomia.catalog.gate.oid4vp;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.gnap.jose.CompactJwt;
import okhttp3.Request;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.result.Result;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Whether a credential was revoked or suspended, from the Bitstring status list its issuer publishes (W3C). The list
 * is itself a credential and has to be signed by that same issuer. Each one is kept for five minutes.
 */
public class StatusListChecker {

    private static final Duration KEPT_FOR = Duration.ofMinutes(5);

    private final EdcHttpClient http;
    private final JwtSignatures signatures;
    private final Clock clock;
    private final Map<String, Published> cache = new ConcurrentHashMap<>();

    public StatusListChecker(EdcHttpClient http, DidResolver dids, Clock clock) {
        this.http = http;
        this.signatures = new JwtSignatures(dids);
        this.clock = clock;
    }

    /** A list as read: whose it is and until when it is not asked for again. */
    private record Published(String issuer, String purpose, StatusList list, Instant freshUntil) {

        boolean isFor(StatusEntry entry) {
            return issuer.equals(entry.issuer()) && purpose.equals(entry.purpose());
        }
    }

    /** The status of the credential {@code entry} belongs to; unknown when its list cannot be read or trusted. */
    public StatusCheck check(StatusEntry entry) {
        var published = published(entry);
        if (published.failed()) {
            return StatusCheck.unknown("status list not checked: " + published.getFailureDetail());
        }
        var list = published.getContent().list();
        if (!list.has(entry.index())) {
            return StatusCheck.unknown("status list index %d is out of range".formatted(entry.index()));
        }
        if (!list.isSet(entry.index())) {
            return StatusCheck.VALID;
        }
        return StatusEntry.REVOCATION.equals(entry.purpose()) ? StatusCheck.REVOKED : StatusCheck.SUSPENDED;
    }

    private Result<Published> published(StatusEntry entry) {
        var now = clock.instant();
        var cached = cache.get(entry.listUrl());
        if (cached != null && cached.freshUntil().isAfter(now)) {
            return cached.isFor(entry) ? Result.success(cached) : Result.failure("the list belongs to another issuer or purpose");
        }
        Result<Published> read = fetch(entry.listUrl())
                .compose(jwt -> read(jwt, entry))
                .map(list -> new Published(entry.issuer(), entry.purpose(), list, now.plus(KEPT_FOR)));
        read.onSuccess(fresh -> cache.put(entry.listUrl(), fresh));
        return read;
    }

    private Result<CompactJwt> fetch(String url) {
        try (var response = http.execute(new Request.Builder().url(url).get().build())) {
            if (!response.isSuccessful() || response.body() == null) {
                return Result.failure("%s answered %d".formatted(url, response.code()));
            }
            return Result.success(CompactJwt.parse(response.body().string()));
        } catch (IOException e) {
            return Result.failure("%s not reachable: %s".formatted(url, e.getMessage()));
        } catch (IllegalArgumentException e) {
            return Result.failure("the list is not a JWT");
        }
    }

    /** The bits of a list signed by the issuer of the credential and for the same purpose. */
    private Result<StatusList> read(CompactJwt jwt, StatusEntry entry) {
        if (signatures.signer(jwt).failed()) {
            return Result.failure("the list signature does not verify");
        }
        var claims = jwt.payload();
        var document = VcJson.document(claims, "vc");
        if (!DidResolver.did(jwt.kid()).equals(entry.issuer()) || !entry.issuer().equals(VcJson.idOf(document.get("issuer")))
                || !entry.issuer().equals(claims.getString("iss", entry.issuer()))) {
            return Result.failure("the list is not signed by the credential's issuer");
        }
        var subject = JsonText.object(document, "credentialSubject").orElse(null);
        if (subject == null) {
            return Result.failure("the list has no credentialSubject");
        }
        if (!entry.purpose().equals(subject.getString("statusPurpose", null))) {
            return Result.failure("the list has another statusPurpose");
        }
        return StatusList.decode(subject.getString("encodedList", ""));
    }
}
