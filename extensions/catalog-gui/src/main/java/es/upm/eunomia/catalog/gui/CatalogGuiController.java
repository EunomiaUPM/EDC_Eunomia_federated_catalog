package es.upm.eunomia.catalog.gui;

import jakarta.json.Json;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.spi.monitor.Monitor;

import java.util.function.Supplier;

/**
 * The console and the calls it makes, on one web context.
 * <ul>
 *     <li>{@code GET /federation.json}: the enrolled agents and their cached catalogs, the same read a consumer gets
 *     with a read grant (G3), taken in process.</li>
 *     <li>{@code GET /registry.json}: every enrollment, whatever its state, with its crawl grant (G2).</li>
 *     <li>{@code GET /grants.json}: the latest grants the gate received (G1 enrollment, G3 read).</li>
 *     <li>{@code GET /gui-config.json}: this catalog's DID.</li>
 *     <li>anything else: the built console ({@link StaticAssets}).</li>
 * </ul>
 */
@Path("/")
public class CatalogGuiController {

    private final StaticAssets assets;
    private final Supplier<String> federation;
    private final Supplier<String> registry;
    private final Supplier<String> grants;
    private final Supplier<String> participantId;
    private final Monitor monitor;

    public CatalogGuiController(StaticAssets assets, Supplier<String> federation, Supplier<String> registry,
                                Supplier<String> grants, Supplier<String> participantId, Monitor monitor) {
        this.assets = assets;
        this.federation = federation;
        this.registry = registry;
        this.grants = grants;
        this.participantId = participantId;
        this.monitor = monitor;
    }

    /** What a consumer reads (G3), taken in process. */
    @GET
    @Path("federation.json")
    @Produces(MediaType.APPLICATION_JSON)
    public Response federation() {
        return document("Federation", federation);
    }

    /** Every enrollment, with its crawl grant. */
    @GET
    @Path("registry.json")
    @Produces(MediaType.APPLICATION_JSON)
    public Response registry() {
        return document("Registry", registry);
    }

    /** The latest grants the gate received. */
    @GET
    @Path("grants.json")
    @Produces(MediaType.APPLICATION_JSON)
    public Response grants() {
        return document("Grants", grants);
    }

    /** The JSON of {@code source}, or 503 while it cannot be read. */
    private Response document(String name, Supplier<String> source) {
        try {
            return Response.ok(source.get()).header("Cache-Control", "no-store").build();
        } catch (RuntimeException e) {
            monitor.warning("%s not read: %s".formatted(name, e.getMessage()));
            return Response.status(503).build();
        }
    }

    /** This catalog's DID, for the console's header. */
    @GET
    @Path("gui-config.json")
    @Produces(MediaType.APPLICATION_JSON)
    public Response config() {
        var id = participantId.get();
        var config = Json.createObjectBuilder().add("participantId", id == null ? "" : id).build();
        return Response.ok(config.toString()).header("Cache-Control", "no-store").build();
    }

    /** The console. */
    @GET
    public Response root() {
        return asset("");
    }

    /** A file of the console, or the console itself for one of its routes. */
    @GET
    @Path("{path: .+}")
    public Response asset(@PathParam("path") String path) {
        if (!assets.bundled()) {
            return Response.status(404).type(MediaType.TEXT_PLAIN_TYPE)
                    .entity("The console is not in this build: run `npm run build` in gui/ before the Gradle build.")
                    .build();
        }
        return assets.resolve(path)
                .map(a -> Response.ok(a.bytes(), a.contentType())
                        .header("Cache-Control", a.immutable() ? "public, max-age=31536000, immutable" : "no-cache")
                        .header("X-Content-Type-Options", "nosniff")
                        .build())
                .orElseGet(() -> Response.status(404).build());
    }
}
