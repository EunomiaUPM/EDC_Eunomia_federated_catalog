package es.upm.eunomia.catalog.gate.oid4vp;

import com.nimbusds.jose.jwk.RSAKey;
import jakarta.json.Json;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DidResolverTest {

    private static final KeyPair KEY = rsa();

    private final EdcHttpClient http = mock(EdcHttpClient.class);
    private final Map<String, String> served = new HashMap<>();
    private final List<String> fetched = new ArrayList<>();
    private final DidResolver resolver = new DidResolver(http);

    @BeforeEach
    void serve() throws IOException {
        when(http.execute(any(Request.class))).thenAnswer(call -> {
            Request request = call.getArgument(0);
            var url = request.url().toString();
            fetched.add(url);
            var body = served.get(url);
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(body == null ? 404 : 200)
                    .message("").body(ResponseBody.create(body == null ? "" : body, null)).build();
        });
    }

    @Test
    void readsTheKeyOfADidJwkWithoutTheNetwork() {
        var did = didJwk(KEY);

        var key = resolver.key(did + "#0");

        assertThat(key.getContent().getEncoded()).isEqualTo(KEY.getPublic().getEncoded());
        assertThat(fetched).isEmpty();
    }

    @Test
    void aDidJwkHasOnlyMethodZero() {
        assertThat(resolver.key(didJwk(KEY) + "#1").getFailureDetail()).contains("#0");
    }

    @Test
    void readsADidWebFromItsWellKnownDocument() {
        var did = "did:web:agent.example";
        served.put("https://agent.example/.well-known/did.json", document(did, did + "#key-1"));

        var key = resolver.key(did + "#key-1");

        assertThat(key.getContent().getEncoded()).isEqualTo(KEY.getPublic().getEncoded());
    }

    @Test
    void readsALocalDidWebWithAPortOverHttpAndAMethodNamedByItsFragment() {
        var did = "did:web:127.0.0.1%3A1200";
        served.put("http://127.0.0.1:1200/.well-known/did.json", document(did, "#0"));

        assertThat(resolver.key(did + "#0").succeeded()).isTrue();
    }

    @Test
    void readsADidWebWithAPath() {
        var did = "did:web:authority.example:issuers:main";
        served.put("https://authority.example/issuers/main/did.json", document(did, did + "#0"));

        assertThat(resolver.key(did + "#0").succeeded()).isTrue();
    }

    @Test
    void refusesADocumentOfAnotherDid() {
        served.put("https://agent.example/.well-known/did.json", document("did:web:attacker.example", "#0"));

        assertThat(resolver.key("did:web:agent.example#0").getFailureDetail()).contains("another id");
    }

    @Test
    void refusesAMethodTheDocumentDoesNotHave() {
        var did = "did:web:agent.example";
        served.put("https://agent.example/.well-known/did.json", document(did, did + "#key-1"));

        assertThat(resolver.key(did + "#key-2").failed()).isTrue();
    }

    @Test
    void anUnreachableDidWebDoesNotResolve() {
        assertThat(resolver.key("did:web:gone.example#0").getFailureDetail()).contains("404");
    }

    @Test
    void theOriginOfADidWebIsItsDomain() {
        assertThat(DidResolver.webOrigin("did:web:agent.example")).isEqualTo("https://agent.example");
        assertThat(DidResolver.webOrigin("did:web:127.0.0.1%3A1200")).isEqualTo("http://127.0.0.1:1200");
        assertThat(DidResolver.webOrigin("did:web:host.docker.internal%3A1100:agents:a")).isEqualTo("http://host.docker.internal:1100");
    }

    private static String document(String did, String methodId) {
        var jwk = Json.createReader(new java.io.StringReader(new RSAKey.Builder((RSAPublicKey) KEY.getPublic()).build().toJSONString())).readObject();
        return Json.createObjectBuilder()
                .add("id", did)
                .add("verificationMethod", Json.createArrayBuilder().add(Json.createObjectBuilder()
                        .add("id", methodId).add("type", "JsonWebKey2020").add("controller", did).add("publicKeyJwk", jwk)))
                .build().toString();
    }

    static String didJwk(KeyPair key) {
        var jwk = new RSAKey.Builder((RSAPublicKey) key.getPublic()).build().toJSONString();
        return "did:jwk:" + Base64.getUrlEncoder().withoutPadding().encodeToString(jwk.getBytes(StandardCharsets.UTF_8));
    }

    static KeyPair rsa() {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
