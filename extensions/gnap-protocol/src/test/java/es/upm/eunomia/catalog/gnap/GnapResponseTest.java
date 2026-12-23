package es.upm.eunomia.catalog.gnap;

import jakarta.json.Json;
import org.junit.jupiter.api.Test;

import java.io.StringReader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GnapResponseTest {

    @Test
    void parsesEveryKindYmirSends() {
        assertThat(parse("{\"error\":\"request_denied\"}").error()).isEqualTo("request_denied");
        assertThat(parse("{\"continue\":{\"uri\":\"u\",\"access_token\":{\"value\":\"c\"}}}").kind()).isEqualTo(GnapResponse.Kind.PROCESSING);
        var pending = parse("{\"continue\":{\"uri\":\"u\",\"wait\":5,\"access_token\":{\"value\":\"c\"}},\"interact\":{\"oid4vp\":\"vp\",\"finish\":\"n\"}}");
        assertThat(pending.kind()).isEqualTo(GnapResponse.Kind.PENDING);
        assertThat(pending.continuation()).isEqualTo(new GnapResponse.Continuation("u", "c", 5L));
        var token = parse("{\"access_token\":{\"value\":\"t\",\"access\":[],\"expires_in\":10}}");
        assertThat(token.accessToken()).isEqualTo(new GnapResponse.AccessToken("t", 10L, null, null, null));
        assertThat(parse("{\"credential_response\":{\"credential_uri\":\"o\",\"credential_type_config\":[]}}").credentialUri()).isEqualTo("o");
    }

    @Test
    void rejectsAnythingElse() {
        assertThatThrownBy(() -> parse("{\"message\":\"Route not found\"}")).isInstanceOf(IllegalArgumentException.class);
    }

    private static GnapResponse parse(String json) {
        return GnapResponse.parse(Json.createReader(new StringReader(json)).readObject());
    }
}
