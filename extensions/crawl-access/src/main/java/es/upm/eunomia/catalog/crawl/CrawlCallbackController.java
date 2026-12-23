package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.common.JsonText;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.ServiceFailure;

/**
 * GNAP finish callback ({@code finish.method = push}): where an agent posts the outcome once it has verified the
 * wallet's presentation. The id in the path is the grant's random callback id, and the hash proves the post comes from
 * the gate the request went to. As in ds-protocol, the grant is continued before answering.
 */
@Path("/gnap/callback")
public class CrawlCallbackController {

    private final CrawlGrantCallback callback;
    private final Monitor monitor;

    public CrawlCallbackController(CrawlGrantCallback callback, Monitor monitor) {
        this.callback = callback;
        this.monitor = monitor;
    }

    @POST
    @Path("/{id}")
    @Consumes(MediaType.WILDCARD)
    public Response finish(@PathParam("id") String id, byte[] body) {
        var json = JsonText.object(body);
        if (json.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        var result = callback.finish(id, json.get());
        if (result.succeeded()) {
            return Response.ok().build();
        }
        monitor.warning("GNAP callback %s refused: %s".formatted(id, result.getFailureDetail()));
        var unknown = result.reason() == ServiceFailure.Reason.NOT_FOUND;
        return Response.status(unknown ? Response.Status.NOT_FOUND : Response.Status.BAD_REQUEST).build();
    }
}
