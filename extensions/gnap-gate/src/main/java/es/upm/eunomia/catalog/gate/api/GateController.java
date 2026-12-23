package es.upm.eunomia.catalog.gate.api;

import es.upm.eunomia.catalog.gate.ContinuationService;
import es.upm.eunomia.catalog.gate.GateEndpoints;
import es.upm.eunomia.catalog.gate.GrantRequestService;
import es.upm.eunomia.catalog.gate.TokenManagementService;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import static es.upm.eunomia.catalog.gate.api.RequestBodies.limited;
import static es.upm.eunomia.catalog.gate.api.RequestBodies.signed;

/** The GNAP endpoints agents call, every one of them with a signed request. */
@Path(GateEndpoints.GATE)
@Consumes(MediaType.WILDCARD)
public class GateController {

    private final GrantRequestService requests;
    private final ContinuationService continuations;
    private final TokenManagementService tokens;

    public GateController(GrantRequestService requests, ContinuationService continuations, TokenManagementService tokens) {
        this.requests = requests;
        this.continuations = continuations;
        this.tokens = tokens;
    }

    /** Asks for a grant. */
    @POST
    @Path("access")
    public Response request(@Context HttpHeaders headers, byte[] body) {
        return limited(body, () -> Answers.ok(requests.request(signed("POST", headers, body))));
    }

    /** Gets the tokens once the wallet presented. */
    @POST
    @Path("continue/{id}")
    public Response continueGrant(@PathParam("id") String id, @Context HttpHeaders headers, byte[] body) {
        return limited(body, () -> Answers.ok(continuations.continueGrant(id, signed("POST", headers, body))));
    }

    /** Asks for more on an approved grant. */
    @PATCH
    @Path("continue/{id}")
    public Response modify(@PathParam("id") String id, @Context HttpHeaders headers, byte[] body) {
        return limited(body, () -> Answers.ok(continuations.modify(id, signed("PATCH", headers, body))));
    }

    /** Replaces the tokens. */
    @POST
    @Path("token/{id}")
    public Response rotate(@PathParam("id") String id, @Context HttpHeaders headers, byte[] body) {
        return limited(body, () -> Answers.ok(tokens.rotate(id, signed("POST", headers, body))));
    }

    /** Ends the grant. */
    @DELETE
    @Path("token/{id}")
    public Response revoke(@PathParam("id") String id, @Context HttpHeaders headers) {
        tokens.revoke(id, signed("DELETE", headers, null));
        return Answers.empty(204);
    }
}
