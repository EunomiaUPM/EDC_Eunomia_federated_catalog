package es.upm.eunomia.catalog.identity;

import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.Request;

/**
 * Collapses a {@code Content-Type} repeated with the same value into one. Fafnir 0.6.0 sends the header twice when it
 * fetches the OID4VP request object, and Jersey answers 400 to that before any JAX-RS filter runs. Different values
 * are left for Jersey to refuse.
 */
final class SingleContentTypeCustomizer implements HttpConfiguration.Customizer {

    @Override
    public Request customize(Request request, HttpFields.Mutable responseHeaders) {
        var values = request.getHeaders().getValuesList(HttpHeader.CONTENT_TYPE);
        if (values.size() < 2) {
            return request;
        }
        var first = values.get(0).strip();
        if (!values.stream().allMatch(value -> value.strip().equalsIgnoreCase(first))) {
            return request;
        }
        var headers = HttpFields.build(request.getHeaders()).put(HttpHeader.CONTENT_TYPE, first).asImmutable();
        return new Request.Wrapper(request) {
            @Override
            public HttpFields getHeaders() {
                return headers;
            }
        };
    }
}
