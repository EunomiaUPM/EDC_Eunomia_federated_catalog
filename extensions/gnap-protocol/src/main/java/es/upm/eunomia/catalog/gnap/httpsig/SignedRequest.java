package es.upm.eunomia.catalog.gnap.httpsig;

import java.util.List;
import java.util.Map;

/** A request as received; header names in lower case, each with every value it came with. */
public record SignedRequest(String method, String targetUri, byte[] body, Map<String, List<String>> headers) {

    /** The combined value of a header, null when absent. */
    public String header(String name) {
        var values = headers.get(name);
        return values == null || values.isEmpty() ? null : String.join(", ", values.stream().map(String::strip).toList());
    }

    /** The same request, addressed to {@code targetUri}: the URL the server published, not the one it was reached by. */
    public SignedRequest at(String targetUri) {
        return new SignedRequest(method, targetUri, body, headers);
    }

    boolean hasBody() {
        return body != null && body.length != 0;
    }

    /** The {@code Content-Digest} its body should come with. */
    String expectedDigest() {
        return SignatureBase.contentDigest(body == null ? new byte[0] : body);
    }
}
