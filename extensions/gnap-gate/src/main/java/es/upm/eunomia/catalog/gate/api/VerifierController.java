package es.upm.eunomia.catalog.gate.api;

import es.upm.eunomia.catalog.gate.GateEndpoints;
import es.upm.eunomia.catalog.gate.PresentationService;
import jakarta.json.JsonValue;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import static es.upm.eunomia.catalog.gate.api.RequestBodies.form;
import static es.upm.eunomia.catalog.gate.api.RequestBodies.limited;

/** The OID4VP endpoints wallets call: what to present, and the presentation. */
@Path(GateEndpoints.VERIFIER)
@Consumes(MediaType.WILDCARD)
public class VerifierController {

    private static final String REQUEST_OBJECT = "application/oauth-authz-req+jwt";

    private final PresentationService presentations;

    public VerifierController(PresentationService presentations) {
        this.presentations = presentations;
    }

    /** The signed request object. */
    @GET
    @Path("request/{state}")
    public Response request(@PathParam("state") String state) {
        return requestObject(state, null);
    }

    /** The same, with the nonce of a wallet that wants to know it is fresh. */
    @POST
    @Path("request/{state}")
    public Response request(@PathParam("state") String state, byte[] body) {
        return limited(body, () -> requestObject(state, form(body).get("wallet_nonce")));
    }

    /** The wallet's answer. */
    @POST
    @Path("verify/{state}")
    public Response present(@PathParam("state") String state, byte[] body) {
        return limited(body, () -> {
            presentations.present(state, form(body));
            return Answers.ok(JsonValue.EMPTY_JSON_OBJECT);
        });
    }

    private Response requestObject(String state, String walletNonce) {
        return presentations.requestObject(state, walletNonce)
                .map(jwt -> Response.ok(jwt, REQUEST_OBJECT).header("Cache-Control", "no-store").build())
                .orElseGet(() -> Answers.empty(404));
    }
}
