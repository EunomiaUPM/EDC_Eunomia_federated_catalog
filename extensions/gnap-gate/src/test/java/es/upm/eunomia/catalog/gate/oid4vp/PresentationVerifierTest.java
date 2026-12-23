package es.upm.eunomia.catalog.gate.oid4vp;

import com.nimbusds.jose.jwk.RSAKey;
import es.upm.eunomia.catalog.gnap.jose.Jws;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.io.IOException;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Every case runs with holder and issuer named by did:jwk (key in the DID) and by did:web (key in a served document). */
class PresentationVerifierTest {

    private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");
    private static final String CLIENT_ID = "decentralized_identifier:did:jwk:catalog";
    private static final String NONCE = "request-nonce";
    private static final String TYPE = "DataSpaceParticipant";
    private static final String LIST_URL = "https://authority.example/status/1";
    private static final PresentationVerifier.Expectation EXPECTED = new PresentationVerifier.Expectation(CLIENT_ID, NONCE, List.of(TYPE));

    private static final KeyPair HOLDER_KEY = rsa();
    private static final KeyPair ISSUER_KEY = rsa();

    enum Method { JWK, WEB }

    private final EdcHttpClient http = mock(EdcHttpClient.class);
    private final Map<String, String> served = new HashMap<>();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final DidResolver dids = new DidResolver(http);
    private final StatusListChecker statuses = new StatusListChecker(http, dids, clock);
    private String holder;
    private String issuer;
    private PresentationVerifier verifier;

    /** Names holder and issuer with {@code method}, publishes their documents and a clean revocation list. */
    private void use(Method method) throws IOException {
        when(http.execute(any(Request.class))).thenAnswer(call -> {
            Request request = call.getArgument(0);
            var body = served.get(request.url().toString());
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(body == null ? 404 : 200).message("")
                    .body(ResponseBody.create(body == null ? "" : body, null)).build();
        });
        if (method == Method.JWK) {
            holder = didJwk(HOLDER_KEY);
            issuer = didJwk(ISSUER_KEY);
        } else {
            holder = "did:web:agent.example";
            issuer = "did:web:127.0.0.1%3A1500";
            served.put("https://agent.example/.well-known/did.json", document(holder, HOLDER_KEY));
            served.put("http://127.0.0.1:1500/.well-known/did.json", document(issuer, ISSUER_KEY));
        }
        verifier = new PresentationVerifier(dids, statuses, () -> Set.of(issuer), clock);
        serveList(ISSUER_KEY, issuer, -1);
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void acceptsAPresentationOfATrustedCredential(Method method) throws IOException {
        use(method);

        var result = verifier.verify(vpToken(vp(credential().build()).build()), EXPECTED);

        assertThat(result.succeeded()).as(result.getFailureMessages().toString()).isTrue();
        var verified = result.getContent();
        assertThat(verified.holderDid()).isEqualTo(holder);
        assertThat(verified.holderKey().getEncoded()).isEqualTo(HOLDER_KEY.getPublic().getEncoded());
        assertThat(verified.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));
        assertThat(verified.statusEntries()).containsExactly(new StatusEntry(issuer, "revocation", LIST_URL, 42));
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void refusesAnotherNonce(Method method) throws IOException {
        use(method);
        var token = vpToken(vp(credential().build()).add("nonce", "other").build());

        assertThat(verifier.verify(token, EXPECTED).getFailureDetail()).contains("another request");
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void refusesAPresentationForAnotherVerifier(Method method) throws IOException {
        use(method);
        var token = vpToken(vp(credential().build()).add("aud", "decentralized_identifier:did:web:elsewhere").build());

        assertThat(verifier.verify(token, EXPECTED).getFailureDetail()).contains("not addressed");
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void refusesAnUntrustedIssuer(Method method) throws IOException {
        use(method);
        var stranger = rsa();
        var credential = credential().add("iss", didJwk(stranger)).add("vc", vcDoc(didJwk(stranger), holder));

        var token = vpToken(vp(sign(stranger, didJwk(stranger), credential.build())).build());

        assertThat(verifier.verify(token, EXPECTED).getFailureDetail()).contains("does not trust");
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void refusesACredentialIssuedToSomeoneElse(Method method) throws IOException {
        use(method);
        var credential = credential().add("sub", "did:web:someone.else").add("vc", vcDoc(issuer, "did:web:someone.else"));

        var token = vpToken(vp(sign(ISSUER_KEY, issuer, credential.build())).build());

        assertThat(verifier.verify(token, EXPECTED).getFailureDetail()).contains("another holder");
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void refusesAnExpiredCredential(Method method) throws IOException {
        use(method);
        var credential = credential().add("exp", NOW.minus(Duration.ofMinutes(5)).getEpochSecond());

        var token = vpToken(vp(sign(ISSUER_KEY, issuer, credential.build())).build());

        assertThat(verifier.verify(token, EXPECTED).getFailureDetail()).contains("expired");
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void refusesACredentialThatNamesAnotherIssuerThanItsSigner(Method method) throws IOException {
        use(method);
        var credential = credential().add("vc", vcDoc("did:web:authority.example", holder));

        var token = vpToken(vp(sign(ISSUER_KEY, issuer, credential.build())).build());

        assertThat(verifier.verify(token, EXPECTED).getFailureDetail()).contains("another issuer");
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void refusesAPresentationSignedByAnotherKey(Method method) throws IOException {
        use(method);
        var forged = sign(rsa(), holder, vp(credential().build()).build());

        assertThat(verifier.verify(wrap(forged), EXPECTED).getFailureDetail()).contains("signature");
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void refusesAnAnswerWithoutTheRequestedType(Method method) throws IOException {
        use(method);
        var credential = credential().add("vc", vcDoc(issuer, holder).add("type", Json.createArrayBuilder().add("VerifiableCredential")));

        var token = vpToken(vp(sign(ISSUER_KEY, issuer, credential.build())).build());

        assertThat(verifier.verify(token, EXPECTED).getFailureDetail()).contains("no " + TYPE);
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void refusesARevokedCredential(Method method) throws IOException {
        use(method);
        serveList(ISSUER_KEY, issuer, 42);

        var result = verifier.verify(vpToken(vp(credential().build()).build()), EXPECTED);

        assertThat(result.getFailureDetail()).contains("revoked");
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void refusesAStatusListSignedBySomeoneElse(Method method) throws IOException {
        use(method);
        var other = rsa();
        serveList(other, didJwk(other), -1);

        var result = verifier.verify(vpToken(vp(credential().build()).build()), EXPECTED);

        assertThat(result.getFailureDetail()).contains("not checked");
    }

    @Test
    void aDidWebHolderWhoseDocumentCannotBeReadIsRefused() throws IOException {
        use(Method.WEB);
        served.remove("https://agent.example/.well-known/did.json");

        assertThat(verifier.verify(vpToken(vp(credential().build()).build()), EXPECTED).getFailureDetail()).contains("signature");
    }

    @Test
    void aDidWebDocumentWithAnotherKeyDoesNotVouchForTheHolder() throws IOException {
        use(Method.WEB);
        served.put("https://agent.example/.well-known/did.json", document(holder, rsa()));

        assertThat(verifier.verify(vpToken(vp(credential().build()).build()), EXPECTED).getFailureDetail()).contains("signature");
    }

    @Test
    void readsAStatusListOncePerPeriod() throws IOException {
        use(Method.JWK);
        var entry = new StatusEntry(issuer, "revocation", LIST_URL, 42);

        assertThat(statuses.check(entry).valid()).isTrue();
        assertThat(statuses.check(entry).valid()).isTrue();

        verify(http, times(1)).execute(any(Request.class));
    }

    // ===== fixtures ===================================================================================================

    private JsonObjectBuilder credential() {
        return Json.createObjectBuilder()
                .add("iss", issuer)
                .add("sub", holder)
                .add("jti", "urn:uuid:1")
                .add("iat", NOW.minus(Duration.ofDays(1)).getEpochSecond())
                .add("exp", NOW.plus(Duration.ofDays(30)).getEpochSecond())
                .add("vc", vcDoc(issuer, holder));
    }

    private static JsonObjectBuilder vcDoc(String issuer, String subject) {
        return Json.createObjectBuilder()
                .add("@context", Json.createArrayBuilder().add("https://www.w3.org/2018/credentials/v1"))
                .add("id", "urn:uuid:1")
                .add("type", Json.createArrayBuilder().add("VerifiableCredential").add(TYPE))
                .add("issuer", issuer)
                .add("credentialSubject", Json.createObjectBuilder().add("id", subject))
                .add("credentialStatus", Json.createObjectBuilder()
                        .add("type", "BitstringStatusListEntry")
                        .add("statusPurpose", "revocation")
                        .add("statusListIndex", "42")
                        .add("statusListCredential", LIST_URL));
    }

    private JsonObjectBuilder vp(JsonObject credentialClaims) {
        return vp(sign(ISSUER_KEY, issuer, credentialClaims));
    }

    private JsonObjectBuilder vp(String credentialJwt) {
        return Json.createObjectBuilder()
                .add("iss", holder)
                .add("aud", CLIENT_ID)
                .add("nonce", NONCE)
                .add("iat", NOW.getEpochSecond())
                .add("exp", NOW.plus(Duration.ofMinutes(5)).getEpochSecond())
                .add("vp", Json.createObjectBuilder()
                        .add("type", Json.createArrayBuilder().add("VerifiablePresentation"))
                        .add("holder", holder)
                        .add("verifiableCredential", Json.createArrayBuilder().add(credentialJwt)));
    }

    private String vpToken(JsonObject vpClaims) {
        return wrap(sign(HOLDER_KEY, holder, vpClaims));
    }

    private static String wrap(String vpJwt) {
        return Json.createObjectBuilder().add(TYPE, Json.createArrayBuilder().add(vpJwt)).build().toString();
    }

    /** Signed by {@code key} under the method {@code #0} of {@code did}. */
    private static String sign(KeyPair key, String did, JsonObject claims) {
        var header = Json.createObjectBuilder().add("alg", "RS256").add("typ", "JWT").add("kid", did + "#0").build();
        return Jws.signRs256(key.getPrivate(), header.toString(), claims.toString());
    }

    /** A 16 KiB revocation list signed by {@code key} as {@code issuer}, with {@code setBit} set (none if negative). */
    private void serveList(KeyPair key, String issuer, int setBit) throws IOException {
        var bits = new byte[131_072 / 8];
        if (setBit >= 0) {
            bits[setBit / 8] |= (byte) (0x80 >> (setBit % 8));
        }
        var gzipped = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(gzipped)) {
            gzip.write(bits);
        }
        var claims = Json.createObjectBuilder()
                .add("iss", issuer)
                .add("vc", Json.createObjectBuilder()
                        .add("type", Json.createArrayBuilder().add("VerifiableCredential").add("BitstringStatusListCredential"))
                        .add("issuer", issuer)
                        .add("credentialSubject", Json.createObjectBuilder()
                                .add("type", "BitstringStatusList")
                                .add("statusPurpose", "revocation")
                                .add("encodedList", "u" + Base64.getUrlEncoder().withoutPadding().encodeToString(gzipped.toByteArray()))))
                .build();
        served.put(LIST_URL, sign(key, issuer, claims));
    }

    /** A did:web document with {@code key} as its method {@code #0}, as DS-Agent and Heimdall publish theirs. */
    private static String document(String did, KeyPair key) {
        var jwk = Json.createReader(new StringReader(new RSAKey.Builder((RSAPublicKey) key.getPublic()).build().toJSONString())).readObject();
        return Json.createObjectBuilder()
                .add("@context", Json.createArrayBuilder().add("https://www.w3.org/ns/did/v1"))
                .add("id", did)
                .add("verificationMethod", Json.createArrayBuilder().add(Json.createObjectBuilder()
                        .add("id", did + "#0").add("type", "JsonWebKey2020").add("controller", did).add("publicKeyJwk", jwk)))
                .add("assertionMethod", Json.createArrayBuilder().add(did + "#0"))
                .build().toString();
    }

    private static String didJwk(KeyPair key) {
        return DidResolverTest.didJwk(key);
    }

    private static KeyPair rsa() {
        return DidResolverTest.rsa();
    }
}
