package es.upm.eunomia.catalog.identity;

import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.server.Request;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SingleContentTypeCustomizerTest {

    private static Request request(String... contentTypes) {
        var headers = HttpFields.build().add(HttpHeader.ACCEPT, "application/oauth-authz-req+jwt");
        for (var contentType : contentTypes) {
            headers.add(HttpHeader.CONTENT_TYPE, contentType);
        }
        var request = mock(Request.class);
        when(request.getHeaders()).thenReturn(headers.asImmutable());
        return request;
    }

    private static Request customized(Request request) {
        return new SingleContentTypeCustomizer().customize(request, HttpFields.build());
    }

    @Test
    void theSameContentTypeTwiceBecomesOne() {
        var headers = customized(request("application/x-www-form-urlencoded", "application/x-www-form-urlencoded ")).getHeaders();
        assertThat(headers.getValuesList(HttpHeader.CONTENT_TYPE)).isEqualTo(List.of("application/x-www-form-urlencoded"));
        assertThat(headers.get(HttpHeader.ACCEPT)).isEqualTo("application/oauth-authz-req+jwt");
    }

    @Test
    void differentContentTypesStayForJerseyToRefuse() {
        var request = request("application/json", "text/plain");
        assertThat(customized(request)).isSameAs(request);
    }

    @Test
    void aSingleContentTypeIsLeftAlone() {
        var request = request("application/json");
        assertThat(customized(request)).isSameAs(request);
    }
}
