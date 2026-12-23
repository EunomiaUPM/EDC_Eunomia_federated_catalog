package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.gate.oid4vp.PresentationVerifier;
import es.upm.eunomia.catalog.gate.oid4vp.StatusEntry;
import es.upm.eunomia.catalog.gate.oid4vp.StatusListChecker;
import es.upm.eunomia.catalog.gate.store.InMemoryGateGrantStore;
import es.upm.eunomia.catalog.gnap.TestIdentity;
import es.upm.eunomia.catalog.gnap.httpsig.HttpSigSigner;
import es.upm.eunomia.catalog.gnap.httpsig.HttpSigVerifier;
import es.upm.eunomia.catalog.gnap.httpsig.SignedRequest;
import es.upm.eunomia.catalog.gnap.jose.Jws;
import es.upm.eunomia.catalog.spi.CatalogIdentity;
import es.upm.eunomia.catalog.spi.Consent;
import es.upm.eunomia.catalog.spi.EnrollmentLifecycle;
import jakarta.json.Json;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonValue;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.transaction.spi.NoopTransactionContext;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The gate as {@link GateServices} wires it, over grants in memory, and an agent that calls it with real signatures.
 * The wallet's credentials, the registry and the agent's own server are mocks.
 */
abstract class GateFixture {

    static final String PUBLIC = "https://catalog.example";
    static final String FINISH = "https://agent.example/api/v1/gnap/callback/42";
    static final String HOLDER = "did:web:agent.example";
    static final String CLIENT_NONCE = "client-nonce";

    final GateEndpoints endpoints = new GateEndpoints(PUBLIC);
    final PresentationVerifier presentations = mock(PresentationVerifier.class);
    final StatusListChecker statusLists = mock(StatusListChecker.class);
    final EnrollmentLifecycle enrollments = mock(EnrollmentLifecycle.class);
    final List<JsonObject> pushes = new ArrayList<>();
    final MovableClock clock = new MovableClock();
    boolean onboarded = true;
    GateServices gate;

    private final HttpSigSigner client = new HttpSigSigner(TestIdentity.identity());
    private final KeyPair catalogKey = rsa();

    /** What the gate answered: a body, or a refusal with its HTTP status. */
    record Answer(int status, JsonObject body) {

        boolean refused() {
            return status >= 400;
        }
    }

    @BeforeEach
    void composeGate() throws IOException {
        var http = mock(EdcHttpClient.class);
        when(http.execute(any(Request.class))).thenAnswer(call -> {
            Request request = call.getArgument(0);
            var buffer = new Buffer();
            request.body().writeTo(buffer);
            pushes.add(json(buffer.readUtf8()));
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(ResponseBody.create("", null)).build();
        });
        when(enrollments.record(any())).thenReturn(Result.success());
        when(enrollments.withdrawByGrant(anyString(), anyString())).thenReturn(Result.success());
        presentedBy(HOLDER, TestIdentity.identity().certificate().getPublicKey(), List.of());
        var settings = new GateSettings("ctx", List.of("DataSpaceParticipant"), true, true,
                Duration.ofHours(1), Duration.ofDays(90), Duration.ofDays(1), Duration.ofDays(1));
        gate = GateServices.compose(new GateServices.Dependencies(new InMemoryGateGrantStore(), enrollments, new Identity(),
                new HttpSigVerifier(Clock.systemUTC()), presentations, statusLists, http, new NoopTransactionContext(), Runnable::run,
                mock(Monitor.class), clock), endpoints, settings);
    }

    /** Runs a call to the gate, turning its refusals into answers. */
    static Answer answer(Supplier<JsonObject> call) {
        try {
            return new Answer(200, call.get());
        } catch (GateException e) {
            return new Answer(e.status(), e.body());
        }
    }

    static Answer answer(Runnable call) {
        return answer(() -> {
            call.run();
            return JsonValue.EMPTY_JSON_OBJECT;
        });
    }

    /** The one consent the registry received. */
    Consent consent() {
        var consent = ArgumentCaptor.forClass(Consent.class);
        verify(enrollments).record(consent.capture());
        return consent.getValue();
    }

    Answer present(String state, Map<String, String> form) {
        return answer(() -> gate.presentations().present(state, form));
    }

    Answer rotate(JsonObject token) {
        var manage = token.getJsonObject("manage");
        var uri = manage.getString("uri");
        return answer(() -> gate.tokens().rotate(lastSegment(uri), signed("POST", uri, new byte[0], managementToken(manage))));
    }

    Answer revoke(JsonObject token) {
        var manage = token.getJsonObject("manage");
        var uri = manage.getString("uri");
        return answer(() -> gate.tokens().revoke(lastSegment(uri), signed("DELETE", uri, new byte[0], managementToken(manage))));
    }

    private static String managementToken(JsonObject manage) {
        return "GNAP " + manage.getJsonObject("access_token").getString("value");
    }

    static String lastSegment(String uri) {
        return uri.substring(uri.lastIndexOf('/') + 1);
    }

    static String errorCode(Answer answer) {
        return answer.body().getJsonObject("error").getString("code");
    }

    JsonObject approve(String type, String location) {
        return approve(Json.createArrayBuilder().add(access(type, location))).getJsonObject("access_token");
    }

    JsonObject approve(JsonArrayBuilder access) {
        return approve(access, FINISH);
    }

    /** The whole continuation answer: {@code continue} and {@code access_token}. */
    JsonObject approve(JsonArrayBuilder access, String finish) {
        var body = request(access, finish).body();
        present(state(body), Map.of("vp_token", "{}"));
        var approved = continueWith(body, pushes.get(pushes.size() - 1).getString("interact_ref"));
        assertThat(approved.status()).isEqualTo(200);
        return approved.body();
    }

    /** DS-Agent's widening: a PATCH of the continuation with the new access and a new interaction. */
    Answer modify(JsonObject approved, JsonArrayBuilder access) {
        var cont = approved.getJsonObject("continue");
        var uri = cont.getString("uri");
        var body = Json.createObjectBuilder()
                .add("access_token", Json.createObjectBuilder().add("access", access))
                .add("interact", Json.createObjectBuilder()
                        .add("start", Json.createArrayBuilder().add("oid4vp"))
                        .add("finish", Json.createObjectBuilder().add("method", "push").add("uri", FINISH + "/2")
                                .add("nonce", CLIENT_NONCE).add("hash_method", "sha-256")))
                .build().toString().getBytes(StandardCharsets.UTF_8);
        return answer(() -> gate.continuations().modify(lastSegment(uri),
                signed("PATCH", uri, body, "GNAP " + cont.getJsonObject("access_token").getString("value"))));
    }

    Answer request(String type, String location) {
        return request(Json.createArrayBuilder().add(access(type, location)), FINISH);
    }

    Answer request(JsonArrayBuilder access, String finish) {
        return answer(() -> gate.requests().request(signed("POST", endpoints.grant(), grantRequest(access, finish), null)));
    }

    Answer continueWith(JsonObject pending, String interactRef) {
        var cont = pending.getJsonObject("continue");
        var uri = cont.getString("uri");
        var payload = Json.createObjectBuilder().add("interact_ref", interactRef).build().toString().getBytes(StandardCharsets.UTF_8);
        return answer(() -> gate.continuations().continueGrant(lastSegment(uri),
                signed("POST", uri, payload, "GNAP " + cont.getJsonObject("access_token").getString("value"))));
    }

    static byte[] grantRequest(JsonArrayBuilder access, String finish) {
        return Json.createObjectBuilder()
                .add("access_token", Json.createObjectBuilder().add("access", access))
                .add("client", Json.createObjectBuilder()
                        .add("key", Json.createObjectBuilder().add("proof", "httpsig").add("cert", TestIdentity.identity().certificateBase64()))
                        .add("display", Json.createObjectBuilder().add("name", "Agent A")))
                .add("interact", Json.createObjectBuilder()
                        .add("start", Json.createArrayBuilder().add("oid4vp"))
                        .add("finish", Json.createObjectBuilder().add("method", "push").add("uri", finish)
                                .add("nonce", CLIENT_NONCE).add("hash_method", "sha-256")))
                .build().toString().getBytes(StandardCharsets.UTF_8);
    }

    static JsonObject access(String type, String location) {
        return Json.createObjectBuilder().add("type", type).add("locations", Json.createArrayBuilder().add(location)).build();
    }

    SignedRequest signed(String method, String target, byte[] body, String authorization) {
        var headers = new HashMap<String, List<String>>();
        client.sign(method, target, body, authorization).forEach((name, value) -> headers.put(name, List.of(value)));
        if (body.length != 0) {
            headers.put("content-type", List.of(HttpSigSigner.CONTENT_TYPE));
            headers.put("content-length", List.of(String.valueOf(body.length)));
        }
        if (authorization != null) {
            headers.put("authorization", List.of(authorization));
        }
        return new SignedRequest(method, null, body, headers);
    }

    void presentedBy(String holder, PublicKey key, List<StatusEntry> statuses) {
        when(presentations.verify(any(), any())).thenReturn(Result.success(
                new PresentationVerifier.Verified(holder, key, clock.instant().plus(Duration.ofDays(365)), statuses)));
    }

    /** The verification state, last segment of the request_uri in the oid4vp link. */
    static String state(JsonObject pending) {
        var link = pending.getJsonObject("interact").getString("oid4vp");
        var query = URI.create(link).getRawQuery();
        for (var pair : query.split("&")) {
            if (pair.startsWith("request_uri=")) {
                var uri = URLDecoder.decode(pair.substring("request_uri=".length()), StandardCharsets.UTF_8);
                return lastSegment(uri);
            }
        }
        throw new IllegalArgumentException(link);
    }

    JsonObject claims(String jwt) throws Exception {
        var parts = jwt.split("\\.");
        var decoder = Base64.getUrlDecoder();
        assertThat(Jws.verify("RS256", catalogKey.getPublic(), (parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII),
                decoder.decode(parts[2]))).isTrue();
        assertThat(json(new String(decoder.decode(parts[0]), StandardCharsets.UTF_8)).getString("typ")).isEqualTo("oauth-authz-req+jwt");
        return json(new String(decoder.decode(parts[1]), StandardCharsets.UTF_8));
    }

    static JsonObject json(String text) {
        try (var reader = Json.createReader(new StringReader(text))) {
            return reader.readObject();
        }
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

    /** Real time, so the client's signatures stay fresh, moved forward to expire tokens. */
    static class MovableClock extends Clock {
        private Duration offset = Duration.ZERO;

        void advance(Duration by) {
            offset = offset.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.now().plus(offset);
        }
    }

    private class Identity implements CatalogIdentity {
        @Override
        public String did() {
            return "did:jwk:catalog";
        }

        @Override
        public boolean onboarded() {
            return onboarded;
        }

        @Override
        public JsonObject publicJwk() {
            return JsonValue.EMPTY_JSON_OBJECT;
        }

        @Override
        public String sign(String typ, JsonObject claims) {
            var header = Json.createObjectBuilder().add("alg", "RS256").add("typ", typ).add("kid", keyId()).build();
            return Jws.signRs256(catalogKey.getPrivate(), header.toString(), claims.toString());
        }
    }
}
