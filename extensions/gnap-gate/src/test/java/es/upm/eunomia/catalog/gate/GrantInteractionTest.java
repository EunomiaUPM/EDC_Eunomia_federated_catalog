package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.gnap.AccessRight;
import es.upm.eunomia.catalog.gnap.InteractionHash;
import es.upm.eunomia.catalog.gnap.TestIdentity;
import jakarta.json.Json;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** From the request of an agent to its tokens, with its wallet in between. */
class GrantInteractionTest extends GateFixture {

    @Test
    void anAgentEnrollsThroughTheWholeInteraction() throws Exception {
        var pending = request(AccessRight.ENROLLMENT, endpoints.registry());
        assertThat(pending.status()).isEqualTo(200);
        var body = pending.body();
        var state = state(body);

        var requestObject = claims(gate.presentations().requestObject(state, "wallet-nonce").orElseThrow());
        assertThat(requestObject.getString("client_id")).isEqualTo("decentralized_identifier:did:jwk:catalog");
        assertThat(requestObject.getString("response_uri")).isEqualTo(endpoints.presentation(state));
        assertThat(requestObject.getString("wallet_nonce")).isEqualTo("wallet-nonce");

        assertThat(present(state, Map.of("vp_token", "{}")).status()).isEqualTo(200);
        var push = pushes.get(0);
        var interactRef = push.getString("interact_ref");
        assertThat(push.getString("hash")).isEqualTo(InteractionHash.compute("sha-256", CLIENT_NONCE,
                body.getJsonObject("interact").getString("finish"), interactRef, endpoints.grant()));

        var approved = continueWith(body, interactRef);
        assertThat(approved.status()).isEqualTo(200);
        var token = approved.body().getJsonObject("access_token");
        assertThat(token.getJsonArray("access").getJsonObject(0).getString("type")).isEqualTo(AccessRight.ENROLLMENT);
        assertThat(token.getJsonObject("manage").getString("uri")).startsWith(endpoints.management(""));
        var consent = consent();
        assertThat(consent.participantContextId()).isEqualTo("ctx");
        assertThat(consent.did()).isEqualTo(HOLDER);
        assertThat(consent.displayName()).isEqualTo("Agent A");
        assertThat(consent.origin()).isEqualTo("https://agent.example");
        verify(enrollments).activate("ctx", HOLDER);
        assertThat(gate.readAccess().reader(token.getString("value"))).as("an enrollment token does not read").isEmpty();
    }

    @Test
    void nothingIsGrantedBeforeTheCatalogIsOnboarded() {
        onboarded = false;

        assertThat(request(AccessRight.ENROLLMENT, endpoints.registry()).status()).isEqualTo(503);
    }

    @Test
    void anEnrollmentNextToAnotherAccessIsRefused() {
        var access = Json.createArrayBuilder()
                .add(access(AccessRight.ENROLLMENT, endpoints.registry()))
                .add(access(AccessRight.DATASET, "https://agent.example/dsp/current/catalog/datasets"));

        assertThat(request(access, FINISH).status()).isEqualTo(400);
    }

    @Test
    void enrollmentAndReadAskedTogetherAreGrantedTogether() {
        var access = Json.createArrayBuilder()
                .add(access(AccessRight.ENROLLMENT, endpoints.registry()))
                .add(access(AccessRight.CATALOG, endpoints.federatedCatalog()));

        var token = approve(access).getJsonObject("access_token");

        assertThat(token.getJsonArray("access")).hasSize(2);
        assertThat(gate.readAccess().reader(token.getString("value"))).isPresent();
        verify(enrollments).record(any());
    }

    @Test
    void aDatasetAccessAtTheCatalogDatasetsIsARead() {
        var token = approve(AccessRight.DATASET, endpoints.federatedDatasets());

        assertThat(gate.readAccess().reader(token.getString("value"))).isPresent();
    }

    @Test
    void aDidWebAgentIsLookedUpAtTheDomainOfItsDid() {
        presentedBy("did:web:provider.example%3A8443", TestIdentity.identity().certificate().getPublicKey(), List.of());

        approve(Json.createArrayBuilder().add(access(AccessRight.ENROLLMENT, endpoints.registry())),
                "https://callbacks.example/api/v1/gnap/callback/7");

        assertThat(consent().did()).isEqualTo("did:web:provider.example%3A8443");
        assertThat(consent().origin()).isEqualTo("https://provider.example:8443");
    }

    @Test
    void aDidJwkAgentIsLookedUpWhereItReceivedThePush() {
        presentedBy("did:jwk:eyJrdHkiOiJSU0EifQ", TestIdentity.identity().certificate().getPublicKey(), List.of());

        approve(Json.createArrayBuilder().add(access(AccessRight.ENROLLMENT, endpoints.registry())),
                "https://agent-b.example:9443/api/v1/gnap/callback/7");

        assertThat(consent().did()).isEqualTo("did:jwk:eyJrdHkiOiJSU0EifQ");
        assertThat(consent().origin()).isEqualTo("https://agent-b.example:9443");
    }

    @Test
    void aRequestSignedForAnotherEndpointIsRefused() {
        var body = grantRequest(Json.createArrayBuilder().add(access(AccessRight.ENROLLMENT, endpoints.registry())), FINISH);

        var answer = answer(() -> gate.requests().request(signed("POST", "https://elsewhere.example/api/v1/gate/access", body, null)));

        assertThat(answer.status()).isEqualTo(401);
    }

    @Test
    void anHttpFinishIsRefusedWhenHttpsIsRequired() {
        var access = Json.createArrayBuilder().add(access(AccessRight.ENROLLMENT, endpoints.registry()));

        assertThat(request(access, "http://agent.example/callback").status()).isEqualTo(400);
    }

    @Test
    void aPresentationByAnotherHolderIsRejectedAndTold() {
        presentedBy("did:web:someone.else", rsa().getPublic(), List.of());
        var body = request(AccessRight.ENROLLMENT, endpoints.registry()).body();

        var answer = present(state(body), Map.of("vp_token", "{}"));

        assertThat(answer.status()).isEqualTo(400);
        assertThat(pushes).hasSize(1);
        assertThat(pushes.get(0).getString("rejected")).contains("not the client");
        assertThat(continueWith(body, "anything").status()).isEqualTo(400);
        verify(enrollments, never()).record(any());
    }

    @Test
    void aWrongInteractionReferenceIsRefused() {
        var body = request(AccessRight.ENROLLMENT, endpoints.registry()).body();
        present(state(body), Map.of("vp_token", "{}"));

        assertThat(continueWith(body, "forged").status()).isEqualTo(400);
    }

    @Test
    void aContinuationWithoutTheGnapTokenIsRefused() {
        var body = request(AccessRight.ENROLLMENT, endpoints.registry()).body();
        present(state(body), Map.of("vp_token", "{}"));
        var uri = body.getJsonObject("continue").getString("uri");
        var payload = Json.createObjectBuilder().add("interact_ref", pushes.get(0).getString("interact_ref")).build()
                .toString().getBytes(StandardCharsets.UTF_8);

        var answer = answer(() -> gate.continuations().continueGrant(lastSegment(uri), signed("POST", uri, payload, "GNAP wrong")));

        assertThat(answer.status()).isEqualTo(401);
    }

    @Test
    void aHolderThatRefusesEndsTheInteraction() {
        var body = request(AccessRight.ENROLLMENT, endpoints.registry()).body();

        assertThat(present(state(body), Map.of("error", "access_denied")).status()).isEqualTo(200);

        assertThat(pushes).hasSize(1);
        assertThat(pushes.get(0).getString("rejected")).isEqualTo("presentation refused by the holder");
        assertThat(gate.presentations().requestObject(state(body), null)).isEmpty();
        assertThat(continueWith(body, "anything").status()).isEqualTo(400);
    }

    @Test
    void anInteractionLeftOpenExpires() {
        var body = request(AccessRight.ENROLLMENT, endpoints.registry()).body();
        clock.advance(Duration.ofMinutes(11));

        assertThat(gate.presentations().requestObject(state(body), null)).isEmpty();
        assertThat(present(state(body), Map.of("vp_token", "{}")).status()).isEqualTo(400);
        assertThat(pushes).as("nobody waits for it any more").isEmpty();
    }

    @Test
    void aRefusedEnrollmentIssuesNoTokens() {
        when(enrollments.record(any()))
                .thenReturn(Result.failure("the agent's origin is not https"));
        var body = request(AccessRight.ENROLLMENT, endpoints.registry()).body();
        present(state(body), Map.of("vp_token", "{}"));

        var answer = continueWith(body, pushes.get(0).getString("interact_ref"));

        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.body().getJsonObject("error").getString("code")).isEqualTo("request_denied");
    }

    @Test
    void refusalsNameTheirGnapError() {
        assertThat(errorCode(answer(() -> gate.requests().request(signed("POST", endpoints.grant(), "[]".getBytes(StandardCharsets.UTF_8), null))))).isEqualTo("invalid_request");
        assertThat(errorCode(request("https://example/other", endpoints.registry()))).isEqualTo("invalid_request");
        var unknown = signed("POST", endpoints.continuation("nope"), new byte[0], "GNAP x");
        assertThat(answer(() -> gate.continuations().continueGrant("nope", unknown)).status()).isEqualTo(404);
        assertThat(answer(() -> gate.continuations().modify("nope", unknown)).status()).isEqualTo(404);
        assertThat(answer(() -> gate.tokens().rotate("nope", unknown)).status()).isEqualTo(404);
        assertThat(answer(() -> gate.tokens().revoke("nope", unknown)).status()).isEqualTo(404);
    }
}
