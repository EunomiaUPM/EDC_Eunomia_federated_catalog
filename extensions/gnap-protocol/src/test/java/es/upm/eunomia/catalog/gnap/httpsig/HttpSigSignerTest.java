package es.upm.eunomia.catalog.gnap.httpsig;

import es.upm.eunomia.catalog.gnap.GnapIdentity;
import es.upm.eunomia.catalog.gnap.TestIdentity;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class HttpSigSignerTest {

    /** A request a ds-protocol agent really sent (ymir HttpSig), so the Java base must match it byte for byte. */
    private static final jakarta.json.JsonObject AGENT = TestIdentity.json("agent-signed-request.json");

    @Test
    void verifiesTheSignatureOfARealAgentRequest() throws Exception {
        var body = AGENT.getString("body").getBytes(StandardCharsets.UTF_8);
        var certificate = agentCertificate();

        assertThat(SignatureCheck.contentDigest(body)).isEqualTo(AGENT.getString("contentDigest"));
        assertThat(SignatureCheck.verify(certificate.getPublicKey(), "POST", AGENT.getString("targetUri"), body,
                AGENT.getString("contentType"), null, AGENT.getString("signatureInput"), AGENT.getString("signature"))).isTrue();
    }

    @Test
    void rebuildsTheAgentSignatureParameters() throws Exception {
        var input = AGENT.getString("signatureInput");
        var created = Long.parseLong(group(input, "created=(\\d+)"));
        var nonce = group(input, "nonce=\"([^\"]+)\"");

        var params = HttpSigSigner.signatureParams(HttpSigSigner.components(true, false), created, GnapIdentity.thumbprint(agentCertificate()), nonce);

        assertThat("sig1=" + params).isEqualTo(input);
    }

    @Test
    void agentDidIsTheDidJwkOfItsCertificateKey() throws Exception {
        var did = GnapIdentity.didJwk((RSAPublicKey) agentCertificate().getPublicKey());

        assertThat(did).isEqualTo(AGENT.getString("holderDid"));
    }

    @Test
    void signsWhatTheReceiverVerifies() {
        var identity = TestIdentity.identity();
        var signer = new HttpSigSigner(identity, Clock.fixed(Instant.ofEpochSecond(1_800_000_000L), ZoneOffset.UTC), () -> "n0nce");
        var body = "{\"interact_ref\":\"abc\"}".getBytes(StandardCharsets.UTF_8);

        var headers = signer.sign("post", "https://peer.example/api/v1/gate/continue/1", body, "GNAP cont-token");

        assertThat(headers.get("content-digest")).isEqualTo(SignatureCheck.contentDigest(body));
        assertThat(headers.get("signature-input")).isEqualTo("sig1=(\"@method\" \"@target-uri\" \"content-digest\" "
                + "\"content-length\" \"content-type\" \"authorization\");created=1800000000;keyid=\"" + identity.thumbprint()
                + "\";nonce=\"n0nce\";tag=\"gnap\"");
        var publicKey = identity.certificate().getPublicKey();
        assertThat(SignatureCheck.verify(publicKey, "POST", "https://peer.example/api/v1/gate/continue/1", body,
                HttpSigSigner.CONTENT_TYPE, "GNAP cont-token", headers.get("signature-input"), headers.get("signature"))).isTrue();
        // anything else the receiver rebuilds differently breaks it
        assertThat(SignatureCheck.verify(publicKey, "POST", "https://peer.example/api/v1/gate/continue/2", body,
                HttpSigSigner.CONTENT_TYPE, "GNAP cont-token", headers.get("signature-input"), headers.get("signature"))).isFalse();
        assertThat(SignatureCheck.verify(publicKey, "POST", "https://peer.example/api/v1/gate/continue/1", body,
                HttpSigSigner.CONTENT_TYPE, "GNAP other", headers.get("signature-input"), headers.get("signature"))).isFalse();
    }

    @Test
    void signsAnEmptyBody() {
        var identity = TestIdentity.identity();
        var headers = new HttpSigSigner(identity).sign("DELETE", "https://peer.example/api/v1/gate/token/x", new byte[0], "GNAP m");

        assertThat(SignatureCheck.verify(identity.certificate().getPublicKey(), "DELETE", "https://peer.example/api/v1/gate/token/x",
                new byte[0], HttpSigSigner.CONTENT_TYPE, "GNAP m", headers.get("signature-input"), headers.get("signature"))).isTrue();
        assertThat(headers).doesNotContainKey("content-digest");
        assertThat(headers.get("signature-input"))
                .startsWith("sig1=(\"@method\" \"@target-uri\" \"authorization\")")
                .doesNotContain(";alg=");
    }

    @Test
    void noncesAreRandomAndShapedLikeYmirOnes() {
        assertThat(HttpSigSigner.randomNonce()).matches("[A-Za-z0-9]{32}").isNotEqualTo(HttpSigSigner.randomNonce());
    }

    private static X509Certificate agentCertificate() throws Exception {
        var client = jakarta.json.Json.createReader(new java.io.StringReader(AGENT.getString("body"))).readObject();
        var der = Base64.getDecoder().decode(client.getJsonObject("client").getJsonObject("key").getString("cert"));
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
    }

    private static String group(String text, String regex) {
        var matcher = Pattern.compile(regex).matcher(text);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }
}
