package es.upm.eunomia.catalog.gnap.httpsig;

import es.upm.eunomia.catalog.gnap.TestIdentity;
import jakarta.json.Json;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class HttpSigVerifierTest {

    private static final jakarta.json.JsonObject AGENT = TestIdentity.json("agent-signed-request.json");
    private static final long AGENT_CREATED = 1797968836L;

    @Test
    void acceptsARealAgentRequest() {
        var verifier = new HttpSigVerifier(at(AGENT_CREATED + 5));

        assertThat(verifier.verify(agentRequest(AGENT.getString("targetUri")), agentKey()).succeeded()).isTrue();
    }

    @Test
    void refusesTheSameNonceTwice() {
        var verifier = new HttpSigVerifier(at(AGENT_CREATED));
        verifier.verify(agentRequest(AGENT.getString("targetUri")), agentKey());

        assertThat(verifier.verify(agentRequest(AGENT.getString("targetUri")), agentKey()).getFailureDetail()).contains("nonce");
    }

    @Test
    void refusesAnotherTargetUri() {
        var result = new HttpSigVerifier(at(AGENT_CREATED)).verify(agentRequest("http://127.0.0.1:9915/api/v1/gate/access/"), agentKey());

        assertThat(result.getFailureDetail()).contains("does not verify");
    }

    @Test
    void refusesAStaleSignature() {
        var result = new HttpSigVerifier(at(AGENT_CREATED + 31)).verify(agentRequest(AGENT.getString("targetUri")), agentKey());

        assertThat(result.getFailureDetail()).contains("window");
    }

    @Test
    void refusesATamperedBody() {
        var request = agentRequest(AGENT.getString("targetUri"));
        var tampered = new SignedRequest(request.method(), request.targetUri(),
                (AGENT.getString("body") + " ").getBytes(StandardCharsets.UTF_8), request.headers());

        assertThat(new HttpSigVerifier(at(AGENT_CREATED)).verify(tampered, agentKey()).getFailureDetail()).contains("content-digest");
    }

    @Test
    void refusesAnotherKey() {
        var other = ClientKey.parse(Json.createObjectBuilder().add("proof", "httpsig")
                .add("cert", TestIdentity.identity().certificateBase64()).build()).getContent();

        assertThat(new HttpSigVerifier(at(AGENT_CREATED)).verify(agentRequest(AGENT.getString("targetUri")), other)
                .getFailureDetail()).contains("keyid");
    }

    @Test
    void verifiesWhatTheCatalogSignsWithAnAuthorization() {
        var identity = TestIdentity.identity();
        var clock = at(1_800_000_000L);
        var body = "{\"interact_ref\":\"abc\"}".getBytes(StandardCharsets.UTF_8);
        var target = "https://catalog.example/api/v1/gate/continue/1";
        var signed = new HttpSigSigner(identity, clock, () -> "n0nce").sign("POST", target, body, "GNAP cont");
        var headers = new HashMap<String, List<String>>();
        signed.forEach((name, value) -> headers.put(name, List.of(value)));
        headers.put("content-type", List.of(HttpSigSigner.CONTENT_TYPE));
        headers.put("content-length", List.of(String.valueOf(body.length)));
        headers.put("authorization", List.of("GNAP cont"));
        var key = ClientKey.parse(Json.createObjectBuilder().add("proof", "httpsig")
                .add("cert", identity.certificateBase64()).build()).getContent();

        assertThat(new HttpSigVerifier(clock).verify(new SignedRequest("POST", target, body, headers), key)
                .succeeded()).isTrue();

        headers.put("authorization", List.of("GNAP other"));
        assertThat(new HttpSigVerifier(clock).verify(new SignedRequest("POST", target, body, headers), key)
                .failed()).isTrue();
    }

    @Test
    void refusesAnUnsignedAuthorization() {
        var request = agentRequest(AGENT.getString("targetUri"));
        var headers = new HashMap<>(request.headers());
        headers.put("authorization", List.of("GNAP x"));

        var result = new HttpSigVerifier(at(AGENT_CREATED)).verify(
                new SignedRequest("POST", request.targetUri(), request.body(), headers), agentKey());

        assertThat(result.getFailureDetail()).contains("authorization");
    }

    @Test
    void readsAJwkKeyOnlyWithAKid() {
        var jwk = Json.createObjectBuilder().add("kty", "OKP").add("crv", "Ed25519")
                .add("x", "11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo").build();
        var withKid = Json.createObjectBuilder(jwk).add("kid", "k1").build();

        assertThat(ClientKey.parse(Json.createObjectBuilder().add("proof", "httpsig").add("jwk", jwk).build()).failed()).isTrue();
        var key = ClientKey.parse(Json.createObjectBuilder().add("proof", "httpsig").add("jwk", withKid).build());
        assertThat(key.getContent().algorithm()).isEqualTo("EdDSA");
        assertThat(ClientKey.parse(Json.createObjectBuilder().add("proof", "jws").add("jwk", withKid).build()).failed()).isTrue();
    }

    @Test
    void splitsDictionariesOutsideListsAndStrings() {
        assertThat(SignatureInput.members("a=(\"x\" \"y\");k=\"1,2\", b=:YQ==:"))
                .containsOnly(Map.entry("a", "(\"x\" \"y\");k=\"1,2\""), Map.entry("b", ":YQ==:"));
    }

    private static SignedRequest agentRequest(String targetUri) {
        var body = AGENT.getString("body").getBytes(StandardCharsets.UTF_8);
        var headers = Map.of(
                "content-type", List.of(AGENT.getString("contentType")),
                "content-length", List.of(String.valueOf(body.length)),
                "content-digest", List.of(AGENT.getString("contentDigest")),
                "signature-input", List.of(AGENT.getString("signatureInput")),
                "signature", List.of(AGENT.getString("signature")));
        return new SignedRequest("POST", targetUri, body, headers);
    }

    private static ClientKey agentKey() {
        var request = Json.createReader(new StringReader(AGENT.getString("body"))).readObject();
        return ClientKey.parse(request.getJsonObject("client").getJsonObject("key")).getContent();
    }

    private static Clock at(long epochSecond) {
        return Clock.fixed(Instant.ofEpochSecond(epochSecond), ZoneOffset.UTC);
    }
}
