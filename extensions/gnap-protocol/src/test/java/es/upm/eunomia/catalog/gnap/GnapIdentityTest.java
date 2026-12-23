package es.upm.eunomia.catalog.gnap;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GnapIdentityTest {

    @Test
    void loadsKeyCertificateAndDid() {
        var identity = TestIdentity.identity();

        assertThat(identity.did()).startsWith("did:jwk:eyJlIjoiQVFBQiIsImt0eSI6IlJTQSIsIm4iOi");
        assertThat(identity.thumbprint()).matches("[A-Za-z0-9_-]{43}");
        assertThat(identity.certificateBase64()).doesNotContain("-----", "\n").endsWith("=");
    }

    @Test
    void rejectsWhatIsNotPem() {
        assertThatThrownBy(() -> GnapIdentity.fromPem("nope", TestIdentity.resource("test-identity/cert.pem")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
