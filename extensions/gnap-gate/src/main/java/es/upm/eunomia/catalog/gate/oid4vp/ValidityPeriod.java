package es.upm.eunomia.catalog.gate.oid4vp;

import es.upm.eunomia.catalog.common.Instants;
import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import org.eclipse.edc.spi.result.Result;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.stream.Stream;

/** When a JWT counts, from its registered claims and, in a credential, from the dates of the document. */
final class ValidityPeriod {

    static final Duration SKEW = Duration.ofSeconds(30);

    private ValidityPeriod() {
    }

    /** Fails unless {@code now} is within every date given; answers when it ends, null for never. */
    static Result<Instant> end(JsonObject claims, JsonObject document, Instant now) {
        try {
            var starts = Stream.of(seconds(claims, "nbf"), seconds(claims, "iat"), date(document, "validFrom"), date(document, "issuanceDate"));
            if (starts.filter(Objects::nonNull).anyMatch(start -> start.isAfter(now.plus(SKEW)))) {
                return Result.failure("is not valid yet");
            }
            var end = Stream.of(seconds(claims, "exp"), date(document, "validUntil"), date(document, "expirationDate"))
                    .reduce(null, Instants::earliest);
            return end != null && !end.isAfter(now.minus(SKEW)) ? Result.failure("has expired") : Result.success(end);
        } catch (DateTimeParseException e) {
            return Result.failure("has an unreadable validity date");
        }
    }

    private static Instant seconds(JsonObject json, String name) {
        return json.get(name) instanceof JsonNumber number ? Instant.ofEpochSecond(number.longValue()) : null;
    }

    private static Instant date(JsonObject json, String name) {
        return json.get(name) instanceof JsonString text ? Instant.parse(text.getString()) : null;
    }
}
