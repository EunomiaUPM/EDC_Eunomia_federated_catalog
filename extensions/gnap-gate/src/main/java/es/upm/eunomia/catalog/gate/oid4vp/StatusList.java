package es.upm.eunomia.catalog.gate.oid4vp;

import org.eclipse.edc.spi.result.Result;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.zip.GZIPInputStream;

/** The bits of a Bitstring status list, one per credential, the most significant of each byte first. */
record StatusList(byte[] bits) {

    /** The shortest list the specification allows, so that asking for it does not give a credential away. */
    private static final int MIN_BITS = 131_072;

    /** Reads {@code encodedList}: GZIP in multibase base64url, which starts with {@code u}. */
    static Result<StatusList> decode(String encodedList) {
        if (!encodedList.startsWith("u")) {
            return Result.failure("encodedList is not multibase base64url");
        }
        try (var gzip = new GZIPInputStream(new ByteArrayInputStream(Base64.getUrlDecoder().decode(encodedList.substring(1))))) {
            var bits = gzip.readAllBytes();
            return bits.length * 8L < MIN_BITS ? Result.failure("the list is shorter than %d bits".formatted(MIN_BITS))
                    : Result.success(new StatusList(bits));
        } catch (IOException | IllegalArgumentException e) {
            return Result.failure("unreadable encodedList: " + e.getMessage());
        }
    }

    boolean has(long index) {
        return index >= 0 && index / 8 < bits.length;
    }

    boolean isSet(long index) {
        return (bits[(int) (index / 8)] & 0x80 >> index % 8) != 0;
    }
}
