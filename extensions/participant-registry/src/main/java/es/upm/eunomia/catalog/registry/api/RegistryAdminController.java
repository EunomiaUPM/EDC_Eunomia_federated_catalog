package es.upm.eunomia.catalog.registry.api;

import es.upm.eunomia.catalog.registry.EnrollmentService;
import es.upm.eunomia.catalog.spi.FederatedCatalogView;
import jakarta.json.Json;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * The operator's view of the registry on the Management API (behind its key): every enrollment with its crawl
 * grant, and the forced withdrawal of an agent, which revokes its enrollment grant.
 */
@Path("/v1/participant-registry/enrollments")
@Produces(MediaType.APPLICATION_JSON)
public class RegistryAdminController {

    private static final String REASON = "withdrawn by the operator";

    private final FederatedCatalogView catalog;
    private final EnrollmentService enrollments;
    private final String participantContextId;

    public RegistryAdminController(FederatedCatalogView catalog, EnrollmentService enrollments, String participantContextId) {
        this.catalog = catalog;
        this.enrollments = enrollments;
        this.participantContextId = participantContextId;
    }

    @GET
    public Response list() {
        return Response.ok(catalog.enrollments().toString()).build();
    }

    /** 204 when done, 202 while the agent could not be told yet: it is out of the catalog in both cases. */
    @DELETE
    @Path("{did}")
    public Response withdraw(@PathParam("did") String did) {
        var enrollment = enrollments.find(participantContextId, did).orElse(null);
        if (enrollment == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        var withdrawn = enrollments.withdrawByOperator(enrollment, REASON);
        return withdrawn.succeeded() ? Response.noContent().build()
                : Response.accepted(Json.createObjectBuilder().add("pending", withdrawn.getFailureDetail()).build().toString()).build();
    }
}
