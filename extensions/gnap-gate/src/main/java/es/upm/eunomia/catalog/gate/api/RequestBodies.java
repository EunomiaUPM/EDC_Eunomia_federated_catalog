package es.upm.eunomia.catalog.gate.api;

import es.upm.eunomia.catalog.gnap.httpsig.SignedRequest;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** Bodies as they arrive: read raw, because signatures cover their bytes, and up to a size, because anyone can call. */
final class RequestBodies {

    static final int MAX_BYTES = 256 * 1024;

    private RequestBodies() {
    }

    /** What {@code handler} answers, or 413 when {@code body} is too large to look at. */
    static Response limited(byte[] body, Supplier<Response> handler) {
        return body != null && body.length > MAX_BYTES ? Response.status(413).build() : handler.get();
    }

    /** The request as it was signed; the gate knows its own URL, so the one of this call is left out. */
    static SignedRequest signed(String method, HttpHeaders headers, byte[] body) {
        var lowerCased = new HashMap<String, List<String>>();
        headers.getRequestHeaders().forEach((name, values) -> lowerCased.put(name.toLowerCase(Locale.ROOT), values));
        return new SignedRequest(method, null, body, lowerCased);
    }

    /** The fields of an {@code application/x-www-form-urlencoded} body; a repeated one keeps its first value. */
    static Map<String, String> form(byte[] body) {
        var fields = new HashMap<String, String>();
        if (body == null) {
            return fields;
        }
        for (var pair : new String(body, StandardCharsets.UTF_8).split("&")) {
            if (!pair.isEmpty()) {
                var at = pair.indexOf('=');
                fields.putIfAbsent(decode(at < 0 ? pair : pair.substring(0, at)), at < 0 ? "" : decode(pair.substring(at + 1)));
            }
        }
        return fields;
    }

    private static String decode(String text) {
        return URLDecoder.decode(text, StandardCharsets.UTF_8);
    }
}
