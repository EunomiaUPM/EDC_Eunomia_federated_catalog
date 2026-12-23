package es.upm.eunomia.catalog.gate.api;

import es.upm.eunomia.catalog.gate.GateEndpoints;
import es.upm.eunomia.catalog.gate.GateGrant;
import es.upm.eunomia.catalog.gate.PresentationService;
import es.upm.eunomia.catalog.gate.ReadAccess;
import es.upm.eunomia.catalog.spi.CatalogIdentity;
import es.upm.eunomia.catalog.spi.FederatedCatalogView;
import jakarta.json.Json;
import jakarta.json.JsonValue;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PublicApiTest {

    private final GateEndpoints endpoints = new GateEndpoints("https://catalog.example/");

    @Test
    void theDidDocumentAnnouncesTheKeyAndTheServices() {
        var identity = mock(CatalogIdentity.class);
        when(identity.did()).thenReturn("did:jwk:c");
        when(identity.keyId()).thenReturn("did:jwk:c#0");
        when(identity.publicJwk()).thenReturn(Json.createObjectBuilder().add("kty", "RSA").build());

        var answer = new DidDocumentController(identity, endpoints).document();

        assertThat(answer.getEntity()).isEqualTo("{\"@context\":[\"https://www.w3.org/ns/did/v1\","
                + "\"https://w3id.org/security/suites/jws-2020/v1\"],\"id\":\"did:jwk:c\",\"verificationMethod\":[{\"id\":\"did:jwk:c#0\","
                + "\"type\":\"JsonWebKey2020\",\"controller\":\"did:jwk:c\",\"publicKeyJwk\":{\"kty\":\"RSA\"}}],"
                + "\"authentication\":[\"did:jwk:c#0\"],\"assertionMethod\":[\"did:jwk:c#0\"],\"service\":["
                + "{\"type\":\"AuthorizationServer\",\"serviceEndpoint\":\"https://catalog.example/api/v1/gate\"},"
                + "{\"type\":\"FederatedCatalog\",\"serviceEndpoint\":\"https://catalog.example/api/v1/federated-catalog\"},"
                + "{\"type\":\"ParticipantRegistry\",\"serviceEndpoint\":\"https://catalog.example/api/v1/participants\"}]}");
    }

    @Test
    void theFederatedCatalogNeedsAReadToken() {
        var access = mock(ReadAccess.class);
        when(access.reader("good")).thenReturn(Optional.of(mock(GateGrant.class)));
        var catalog = mock(FederatedCatalogView.class);
        when(catalog.catalog()).thenReturn(JsonValue.EMPTY_JSON_OBJECT);
        var controller = new FederatedCatalogController(access, catalog, endpoints);

        assertThat(controller.read("Bearer good").getStatus()).isEqualTo(200);
        var refused = controller.read("Bearer bad");
        assertThat(refused.getStatus()).isEqualTo(401);
        assertThat(refused.getHeaderString("WWW-Authenticate")).isEqualTo("GNAP as_uri=\"https://catalog.example/api/v1/gate/access\"");
        assertThat(controller.read(null).getStatus()).isEqualTo(401);
    }

    @Test
    void aFormKeepsTheFirstValueOfAField() {
        assertThat(RequestBodies.form("a=1&a=2&b=x%20y".getBytes(StandardCharsets.UTF_8))).containsEntry("a", "1").containsEntry("b", "x y");
    }

    @Test
    void aBodyTooLargeIsNotLookedAt() {
        var presentations = mock(PresentationService.class);

        var answer = new VerifierController(presentations).present("state", new byte[RequestBodies.MAX_BYTES + 1]);

        assertThat(answer.getStatus()).isEqualTo(413);
        verifyNoInteractions(presentations);
    }

    @Test
    void aRequestObjectNobodyWaitsForIsNotFound() {
        assertThat(new VerifierController(mock(PresentationService.class)).request("unknown").getStatus()).isEqualTo(404);
    }
}
