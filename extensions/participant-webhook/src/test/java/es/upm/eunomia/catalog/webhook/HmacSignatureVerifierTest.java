package es.upm.eunomia.catalog.webhook;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class HmacSignatureVerifierTest {

    private static final byte[] BODY = "{\"topic\":\"participants:registered\"}".getBytes(StandardCharsets.UTF_8);
    // printf '%s' "$BODY" | openssl dgst -sha256 -hmac heimdall-secret
    private static final String OPENSSL = "sha256=5a702940b8e11cc45e3060d286fab3ece3ee9671db67317f58b5dd18e3e4cd9c";

    private final HmacSignatureVerifier verifier = new HmacSignatureVerifier(() -> "heimdall-secret");

    @Test
    void signsLikeHeimdall() {
        assertThat(HmacSignatureVerifier.signatureOf("heimdall-secret", BODY)).isEqualTo(OPENSSL);
    }

    @Test
    void acceptsTheSignatureOfTheBody() {
        assertThat(verifier.verify(BODY, OPENSSL)).isTrue();
        assertThat(verifier.verify(BODY, OPENSSL.toUpperCase().replace("SHA256=", "sha256="))).isTrue();
    }

    @Test
    void rejectsOtherBodiesAndMalformedHeaders() {
        assertThat(verifier.verify("{}".getBytes(StandardCharsets.UTF_8), OPENSSL)).isFalse();
        assertThat(verifier.verify(BODY, null)).isFalse();
        assertThat(verifier.verify(BODY, OPENSSL.substring("sha256=".length()))).isFalse();
        assertThat(verifier.verify(BODY, "sha256=zz")).isFalse();
        assertThat(verifier.verify(BODY, "sha256=")).isFalse();
    }

    @Test
    void rejectsEverythingWithoutSecret() {
        var withoutSecret = new HmacSignatureVerifier(() -> null);

        assertThat(withoutSecret.hasSecret()).isFalse();
        assertThat(withoutSecret.verify(BODY, OPENSSL)).isFalse();
    }
}
