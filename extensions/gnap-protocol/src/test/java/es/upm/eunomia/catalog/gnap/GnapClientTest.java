package es.upm.eunomia.catalog.gnap;

import es.upm.eunomia.catalog.gnap.httpsig.HttpSigSigner;
import es.upm.eunomia.catalog.gnap.httpsig.SignatureCheck;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.StringReader;

import static org.assertj.core.api.Assertions.assertThat;

class GnapClientTest {

    private static final jakarta.json.JsonArray DATASETS = Json.createArrayBuilder()
            .add(AccessRight.of(AccessRight.DATASET, "http://peer/dsp/current/catalog/datasets")).build();

    private final RecordingServer peer = new RecordingServer();
    private final GnapIdentity identity = TestIdentity.identity();
    private final GnapClient client = new GnapClient(RecordingServer.httpClient(), new HttpSigSigner(identity), "Test Directory");

    @AfterEach
    void stop() {
        peer.close();
    }

    @Test
    void asksForAccessLikeAnAgentAndSignsTheExactUrl() {
        peer.answer("POST", "/api/v1/gate/access", 200, """
                {"continue":{"uri":"%s","access_token":{"value":"cont-1"},"wait":5},
                 "interact":{"oid4vp":"openid4vp://?request_uri=x","finish":"as-nonce"},"instance_id":"i1"}"""
                .formatted(peer.url("/api/v1/gate/continue/i1")));
        var gate = peer.url("/api/v1/gate/access");

        var response = client.requestAccess(gate, DATASETS, "http://fc/cb/1", "client-nonce");

        assertThat(response.succeeded()).isTrue();
        assertThat(response.getContent().kind()).isEqualTo(GnapResponse.Kind.PENDING);
        assertThat(response.getContent().oid4vpUri()).isEqualTo("openid4vp://?request_uri=x");
        assertThat(response.getContent().asNonce()).isEqualTo("as-nonce");
        assertThat(response.getContent().continuation().token()).isEqualTo("cont-1");

        var sent = peer.last();
        var body = json(sent.text());
        assertThat(body.getJsonObject("access_token").getJsonArray("access").getJsonObject(0).toString())
                .isEqualTo("{\"type\":\"https://w3id.org/gnap4ds/dataset\",\"locations\":[\"http://peer/dsp/current/catalog/datasets\"]}");
        assertThat(body.getJsonObject("client").getJsonObject("key").getString("proof")).isEqualTo("httpsig");
        assertThat(body.getJsonObject("client").getJsonObject("key").getString("cert")).isEqualTo(identity.certificateBase64());
        assertThat(body.getJsonObject("client").getString("class_id")).isEqualTo("FederatedCatalog");
        assertThat(body.getJsonObject("client").getJsonObject("display").toString())
                .isEqualTo("{\"name\":\"Test Directory\"}");
        assertThat(body.getJsonObject("interact").toString())
                .isEqualTo("{\"start\":[\"oid4vp\"],\"finish\":{\"method\":\"push\",\"uri\":\"http://fc/cb/1\",\"nonce\":\"client-nonce\",\"hash_method\":\"sha-256\"}}");
        assertSigned(sent, "POST", gate, null);
    }

    @Test
    void asksForACredentialLikeAnAgent() {
        peer.answer("POST", "/api/v1/gate/access", 200, """
                {"credential_response":{"credential_uri":"openid-credential-offer://x","credential_type_config":["DataSpaceParticipant_jwt_vc_json"]}}""");
        var gate = peer.url("/api/v1/gate/access");

        var response = client.requestCredential(gate, "DataSpaceParticipant_jwt_vc_json", "http://fc/cb/o", "n");

        assertThat(response.getContent().kind()).isEqualTo(GnapResponse.Kind.CREDENTIAL);
        assertThat(response.getContent().credentialUri()).isEqualTo("openid-credential-offer://x");
        var body = json(peer.last().text());
        // the shape of the request a ds-protocol agent sends (captured, see agent-signed-request.json)
        var agent = json(TestIdentity.json("agent-signed-request.json").getString("body"));
        assertThat(body.keySet()).isEqualTo(agent.keySet());
        assertThat(body.getJsonObject("credential_request")).isEqualTo(agent.getJsonObject("credential_request"));
        assertThat(body.getJsonObject("client").getJsonObject("display").keySet()).containsExactly("name");
        assertThat(body.getJsonObject("interact").getJsonArray("start")).isEqualTo(agent.getJsonObject("interact").getJsonArray("start"));
        assertThat(body.getJsonObject("interact").getJsonObject("finish").keySet())
                .isEqualTo(agent.getJsonObject("interact").getJsonObject("finish").keySet());
        assertSigned(peer.last(), "POST", gate, null);
    }

    @Test
    void continuesWithTheContinuationTokenSigned() {
        peer.answer("POST", "/api/v1/gate/continue/i1", 200, """
                {"access_token":{"value":"tok","access":[],"expires_in":3600,
                  "manage":{"uri":"http://peer/m/1","access_token":{"value":"mng","expires_in":604800}}}}""");
        var uri = peer.url("/api/v1/gate/continue/i1");

        var response = client.continueGrant(uri, "cont-1", "ref-1");

        var token = response.getContent().accessToken();
        assertThat(token).isEqualTo(new GnapResponse.AccessToken("tok", 3600L, "http://peer/m/1", "mng", 604800L));
        assertThat(peer.last().text()).isEqualTo("{\"interact_ref\":\"ref-1\"}");
        assertSigned(peer.last(), "POST", uri, "GNAP cont-1");
    }

    @Test
    void rotatesAndRevokesWithAnEmptySignedBody() {
        peer.answer("POST", "/api/v1/gate/token/m1", 200, "{\"access_token\":{\"value\":\"tok2\",\"access\":[],\"expires_in\":3600}}");
        peer.answer("DELETE", "/api/v1/gate/token/m1", 204, null);
        var manage = peer.url("/api/v1/gate/token/m1");

        assertThat(client.rotate(manage, "mng").getContent().accessToken().value()).isEqualTo("tok2");
        assertSigned(peer.last(), "POST", manage, "GNAP mng");
        assertThat(client.revoke(manage, "mng").succeeded()).isTrue();
        assertThat(peer.last().method()).isEqualTo("DELETE");
        assertThat(peer.last().header("content-length")).isEqualTo("0");
        assertSigned(peer.last(), "DELETE", manage, "GNAP mng");
    }

    @Test
    void reportsTheGnapErrorOfARefusal() {
        peer.answer("POST", "/api/v1/gate/access", 400, "{\"error\":\"request_denied\"}");

        var response = client.requestAccess(peer.url("/api/v1/gate/access"), DATASETS, "http://fc/cb", "n");

        assertThat(response.failed()).isTrue();
        assertThat(response.getFailureDetail()).contains("400", "request_denied");
    }

    @Test
    void failsOnWhatIsNotAGnapResponse() {
        peer.answer("POST", "/api/v1/gate/access", 502, "<html>bad gateway</html>");

        var response = client.requestAccess(peer.url("/api/v1/gate/access"), DATASETS, "http://fc/cb", "n");

        assertThat(response.getFailureDetail()).contains("502", "without a GNAP response");
    }

    private void assertSigned(RecordingServer.Recorded request, String method, String uri, String authorization) {
        assertThat(request.header("content-type")).isEqualTo("application/json");
        assertThat(request.header("content-digest")).isEqualTo(request.body().length == 0 ? null : SignatureCheck.contentDigest(request.body()));
        assertThat(request.header("authorization")).isEqualTo(authorization);
        assertThat(SignatureCheck.verify(identity.certificate().getPublicKey(), method, uri, request.body(),
                request.header("content-type"), authorization, request.header("signature-input"), request.header("signature")))
                .as("signature over %s %s", method, uri).isTrue();
    }

    private static JsonObject json(String text) {
        try (var reader = Json.createReader(new StringReader(text))) {
            return reader.readObject();
        }
    }
}
