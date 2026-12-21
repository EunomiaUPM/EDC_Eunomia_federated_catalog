package es.upm.eunomia.catalog.gui;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import okhttp3.Request;
import okhttp3.RequestBody;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.monitor.Monitor;

import java.io.IOException;
import java.util.function.Supplier;

/**
 * The console and the three calls it makes, on one web context.
 * <ul>
 *     <li>{@code POST /fc/v4/catalogs/request}: the cached catalogs, from the Management API with its key, which the
 *     browser never sees. Only this request goes through: it is not a proxy of the Management API.</li>
 *     <li>{@code GET /authority/.well-known/federated-catalog}: the authority's participants, for their names.</li>
 *     <li>{@code GET /gui-config.json}: this catalog's DID, left out of the participant list.</li>
 *     <li>anything else: the built console ({@link StaticAssets}).</li>
 * </ul>
 */
@Path("/")
public class CatalogGuiController {

    static final int MAX_QUERY_BYTES = 64 * 1024;
    private static final okhttp3.MediaType JSON = okhttp3.MediaType.get("application/json");

    private final StaticAssets assets;
    private final EdcHttpClient httpClient;
    private final String managementUrl;
    private final Supplier<String> managementKey;
    private final String authorityUrl;
    private final String participantId;
    private final Monitor monitor;

    public CatalogGuiController(StaticAssets assets, EdcHttpClient httpClient, String managementUrl,
                                Supplier<String> managementKey, String authorityUrl, String participantId,
                                Monitor monitor) {
        this.assets = assets;
        this.httpClient = httpClient;
        this.managementUrl = trim(managementUrl);
        this.managementKey = managementKey;
        this.authorityUrl = authorityUrl == null || authorityUrl.isBlank() ? null : trim(authorityUrl);
        this.participantId = participantId;
        this.monitor = monitor;
    }

    @POST
    @Path("fc/v4/catalogs/request")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response catalogs(byte[] query) {
        if (query != null && query.length > MAX_QUERY_BYTES) {
            return Response.status(413).build();
        }
        var builder = new Request.Builder()
                .url(managementUrl + "/v4/catalogs/request")
                .post(RequestBody.create(query == null ? new byte[0] : query, JSON));
        var key = managementKey.get();
        if (key != null) {
            builder.header("x-api-key", key);
        }
        return forward(builder.build(), "Federated Catalog");
    }

    @GET
    @Path("authority/.well-known/federated-catalog")
    @Produces(MediaType.APPLICATION_JSON)
    public Response authority() {
        if (authorityUrl == null) {
            // the console then shows the catalogs by DID
            return Response.status(404).build();
        }
        return forward(new Request.Builder().url(authorityUrl + "/.well-known/federated-catalog").get().build(),
                "authority");
    }

    @GET
    @Path("gui-config.json")
    @Produces(MediaType.APPLICATION_JSON)
    public Response config() {
        var id = participantId == null ? "" : participantId.replace("\\", "\\\\").replace("\"", "\\\"");
        return Response.ok("{\"participantId\":\"" + id + "\"}").header("Cache-Control", "no-store").build();
    }

    @GET
    public Response root() {
        return asset("");
    }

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

    private Response forward(Request request, String source) {
        try (var response = httpClient.execute(request)) {
            var body = response.body() == null ? new byte[0] : response.body().bytes();
            return Response.status(response.code()).entity(body).type(MediaType.APPLICATION_JSON_TYPE)
                    .header("Cache-Control", "no-store").build();
        } catch (IOException e) {
            monitor.warning("%s not reachable at %s: %s".formatted(source, request.url().host(), e.getMessage()));
            return Response.status(502).build();
        }
    }

    private static String trim(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
