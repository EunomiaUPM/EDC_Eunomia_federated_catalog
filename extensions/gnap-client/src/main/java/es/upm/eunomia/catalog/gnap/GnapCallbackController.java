package es.upm.eunomia.catalog.gnap;

import jakarta.json.Json;
import jakarta.json.JsonException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.spi.monitor.Monitor;

import java.io.ByteArrayInputStream;

/**
 * GNAP finish callback ({@code finish.method = push}): where a peer posts {@code interact_ref} and {@code hash}, or
 * {@code rejected}, once it has verified the wallet's presentation. The id in the path is the grant's random
 * callback id, and the hash proves the post comes from the gate the request went to. As in ds-protocol, the grant is
 * continued before answering.
 */
@Path("/gnap/callback")
public class GnapCallbackController {

    private final GnapGrantService grants;
    private final Monitor monitor;

    public GnapCallbackController(GnapGrantService grants, Monitor monitor) {
        this.grants = grants;
        this.monitor = monitor;
    }

    @POST
    @Path("/{id}")
    @Consumes(MediaType.WILDCARD)
    public Response finish(@PathParam("id") String id, byte[] body) {
        jakarta.json.JsonObject json;
        try (var reader = Json.createReader(new ByteArrayInputStream(body == null ? new byte[0] : body))) {
            json = reader.readObject();
        } catch (JsonException | IllegalStateException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        var result = grants.onCallback(id, json);
        if (result.failed()) {
            monitor.warning("GNAP callback %s refused: %s".formatted(id, result.getFailureDetail()));
            return Response.status("unknown grant".equals(result.getFailureDetail()) ? 404 : 400).build();
        }
        return Response.ok().build();
    }
}
