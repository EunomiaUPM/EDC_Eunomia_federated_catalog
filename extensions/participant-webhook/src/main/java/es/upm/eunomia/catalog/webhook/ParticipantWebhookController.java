package es.upm.eunomia.catalog.webhook;

import jakarta.json.Json;
import jakarta.json.JsonException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.crawler.spi.TargetNode;
import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.spi.monitor.Monitor;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.util.List;

/**
 * Receives Heimdall participant events and keeps the {@link TargetNodeDirectory} in step.
 * <p>
 * Every node is written for the participant context of this catalog, keyed by the agent DID, so a repeated
 * registration updates the same row and removing an unknown node is a no-op. Events about this catalog itself
 * (Heimdall announces it too once it holds its credential) are ignored. The {@link ParticipantLifecycleListener}
 * hears every change made to the directory.
 * <p>
 * Status codes: 204 applied or ignored; 401 missing or wrong signature; 400 malformed event; 422 DSP endpoint
 * not allowed; 502 the agent's DSP endpoint could not be resolved; 503 no secret configured. Heimdall retries any
 * non-2xx answer, which suits 502 and 503.
 */
@Path("/participants")
public class ParticipantWebhookController {

    public static final String TOPIC_HEADER = "X-Event-Topic";
    public static final String EVENT_ID_HEADER = "X-Event-Id";

    private final TargetNodeDirectory directory;
    private final HmacSignatureVerifier verifier;
    private final DspEndpointResolver resolver;
    private final Monitor monitor;
    private final String participantContextId;
    private final String protocol;
    private final boolean httpsRequired;
    private final String selfId;
    private final ParticipantLifecycleListener listener;

    public ParticipantWebhookController(TargetNodeDirectory directory, HmacSignatureVerifier verifier,
                                        DspEndpointResolver resolver, Monitor monitor, String participantContextId,
                                        String protocol, boolean httpsRequired) {
        this(directory, verifier, resolver, monitor, participantContextId, protocol, httpsRequired, null,
                ParticipantLifecycleListener.NOOP);
    }

    public ParticipantWebhookController(TargetNodeDirectory directory, HmacSignatureVerifier verifier,
                                        DspEndpointResolver resolver, Monitor monitor, String participantContextId,
                                        String protocol, boolean httpsRequired, String selfId,
                                        ParticipantLifecycleListener listener) {
        this.directory = directory;
        this.verifier = verifier;
        this.resolver = resolver;
        this.monitor = monitor;
        this.participantContextId = participantContextId;
        this.protocol = protocol;
        this.httpsRequired = httpsRequired;
        this.selfId = selfId;
        this.listener = listener;
    }

    @POST
    @Path("/events")
    @Consumes(MediaType.WILDCARD)
    public Response receive(@HeaderParam(HmacSignatureVerifier.HEADER) String signature,
                            @HeaderParam(TOPIC_HEADER) String topicHeader,
                            @HeaderParam(EVENT_ID_HEADER) String eventId,
                            byte[] body) {
        var raw = body == null ? new byte[0] : body;
        eventId = eventId == null ? "without id" : eventId;
        if (!verifier.hasSecret()) {
            monitor.severe("Webhook event %s rejected: the shared secret is not in the vault".formatted(eventId));
            return Response.status(Response.Status.SERVICE_UNAVAILABLE).build();
        }
        if (!verifier.verify(raw, signature)) {
            monitor.warning("Webhook event %s rejected: %s signature".formatted(eventId, signature == null ? "missing" : "invalid"));
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }

        ParticipantEvent event;
        try (var reader = Json.createReader(new ByteArrayInputStream(raw))) {
            event = ParticipantEvent.from(reader.readObject(), topicHeader);
        } catch (JsonException | IllegalStateException e) {
            monitor.warning("Webhook event %s rejected: body is not a JSON object".formatted(eventId));
            return Response.status(Response.Status.BAD_REQUEST).build();
        } catch (IllegalArgumentException e) {
            monitor.warning("Webhook event %s rejected: %s".formatted(eventId, e.getMessage()));
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (event.action() != ParticipantEvent.Action.IGNORE && event.did().equals(selfId)) {
            log(event, "ignored, it is this catalog");
            return Response.noContent().build();
        }

        return switch (event.action()) {
            case REGISTER -> register(event);
            case UNREGISTER -> unregister(event);
            case IGNORE -> {
                log(event, "ignored");
                yield Response.noContent().build();
            }
        };
    }

    private Response register(ParticipantEvent event) {
        if (!allowed(event.baseUrl())) {
            log(event, "rejected, base URL %s is not https".formatted(event.baseUrl()));
            return Response.status(422).build();
        }
        var resolved = resolver.resolve(event.baseUrl());
        if (resolved.failed()) {
            log(event, "failed, no DSP endpoint: " + resolved.getFailureDetail());
            return Response.status(Response.Status.BAD_GATEWAY).build();
        }
        var dspUrl = resolved.getContent();
        if (!allowed(dspUrl)) {
            log(event, "rejected, DSP endpoint %s is not https".formatted(dspUrl));
            return Response.status(422).build();
        }
        var node = new TargetNode(event.did(), event.did(), event.did(), dspUrl, participantContextId, List.of(protocol));
        try {
            directory.insert(node);
        } catch (RuntimeException e) {
            log(event, "failed, directory error: " + e.getMessage());
            return Response.serverError().build();
        }
        log(event, "registered at " + dspUrl);
        listener.registered(participantContextId, event.did(), event.baseUrl(), dspUrl);
        return Response.noContent().build();
    }

    private Response unregister(ParticipantEvent event) {
        try {
            var removed = directory.remove(participantContextId, event.did());
            log(event, removed != null ? "removed" : "not in the directory");
            listener.unregistered(participantContextId, event.did());
        } catch (RuntimeException e) {
            log(event, "failed, directory error: " + e.getMessage());
            return Response.serverError().build();
        }
        return Response.noContent().build();
    }

    private boolean allowed(String url) {
        try {
            var scheme = URI.create(url).getScheme();
            return "https".equalsIgnoreCase(scheme) || (!httpsRequired && "http".equalsIgnoreCase(scheme));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private void log(ParticipantEvent event, String result) {
        monitor.info("Webhook event %s for %s: %s".formatted(event.topic(), event.did(), result));
    }
}
