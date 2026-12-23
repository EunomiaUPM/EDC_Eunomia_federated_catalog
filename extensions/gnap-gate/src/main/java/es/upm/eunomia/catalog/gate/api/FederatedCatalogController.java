package es.upm.eunomia.catalog.gate.api;

import es.upm.eunomia.catalog.gate.GateEndpoints;
import es.upm.eunomia.catalog.gate.ReadAccess;
import es.upm.eunomia.catalog.spi.FederatedCatalogView;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** The federated catalog for whoever holds a read token (G3), sent as {@code Authorization: Bearer}. */
@Path(GateEndpoints.FEDERATED_CATALOG)
public class FederatedCatalogController {

    private static final String BEARER = "Bearer ";

    private final ReadAccess access;
    private final FederatedCatalogView catalog;
    private final GateEndpoints endpoints;

    public FederatedCatalogController(ReadAccess access, FederatedCatalogView catalog, GateEndpoints endpoints) {
        this.access = access;
        this.catalog = catalog;
        this.endpoints = endpoints;
    }

    /** The enrolled agents and their catalogs; without a valid token, 401 with where to ask for one. */
    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Response read(@HeaderParam("Authorization") String authorization) {
        if (access.reader(token(authorization)).isEmpty()) {
            return Response.status(401)
                    .header("WWW-Authenticate", "GNAP as_uri=\"%s\"".formatted(endpoints.grant()))
                    .header("Cache-Control", "no-store")
                    .build();
        }
        return Answers.ok(catalog.catalog());
    }

    private static String token(String authorization) {
        return authorization != null && authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())
                ? authorization.substring(BEARER.length()).strip() : null;
    }
}
