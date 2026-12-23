package es.upm.eunomia.catalog.gate.api;

import es.upm.eunomia.catalog.gate.GateEndpoints;
import es.upm.eunomia.catalog.spi.CatalogIdentity;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * The catalog's DID document, where agents find its key and its services: the gate, the federated catalog and the
 * registry. A did:jwk needs none; ds-protocol agents look for this one all the same.
 */
@Path("/.well-known/did.json")
public class DidDocumentController {

    private final CatalogIdentity identity;
    private final GateEndpoints endpoints;

    public DidDocumentController(CatalogIdentity identity, GateEndpoints endpoints) {
        this.identity = identity;
        this.endpoints = endpoints;
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Response document() {
        var did = identity.did();
        var document = Json.createObjectBuilder()
                .add("@context", Json.createArrayBuilder()
                        .add("https://www.w3.org/ns/did/v1")
                        .add("https://w3id.org/security/suites/jws-2020/v1"))
                .add("id", did)
                .add("verificationMethod", Json.createArrayBuilder().add(Json.createObjectBuilder()
                        .add("id", identity.keyId())
                        .add("type", "JsonWebKey2020")
                        .add("controller", did)
                        .add("publicKeyJwk", identity.publicJwk())))
                .add("authentication", Json.createArrayBuilder().add(identity.keyId()))
                .add("assertionMethod", Json.createArrayBuilder().add(identity.keyId()))
                .add("service", Json.createArrayBuilder()
                        .add(service("AuthorizationServer", endpoints.gate()))
                        .add(service("FederatedCatalog", endpoints.federatedCatalog()))
                        .add(service("ParticipantRegistry", endpoints.registry())))
                .build();
        return Response.ok(document.toString()).header("Cache-Control", "no-cache").build();
    }

    private static JsonObject service(String type, String endpoint) {
        return Json.createObjectBuilder().add("type", type).add("serviceEndpoint", endpoint).build();
    }
}
