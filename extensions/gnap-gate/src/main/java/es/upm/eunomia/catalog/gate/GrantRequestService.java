package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.gnap.Secrets;
import es.upm.eunomia.catalog.gnap.httpsig.SignedRequest;
import es.upm.eunomia.catalog.spi.CatalogIdentity;
import jakarta.json.JsonObject;
import org.eclipse.edc.spi.monitor.Monitor;

import java.time.Clock;

/** Step 1: an agent asks for a grant (RFC 9635, section 2). Nothing is granted yet, only an interaction opened. */
public class GrantRequestService {

    private final GateGrantStore grants;
    private final CatalogIdentity identity;
    private final ClientAuthentication authentication;
    private final AccessPolicy accesses;
    private final GrantResponses responses;
    private final GateEndpoints endpoints;
    private final GateSettings settings;
    private final Monitor monitor;
    private final Clock clock;

    GrantRequestService(GateGrantStore grants, CatalogIdentity identity, ClientAuthentication authentication, AccessPolicy accesses,
                        GrantResponses responses, GateEndpoints endpoints, GateSettings settings, Monitor monitor, Clock clock) {
        this.grants = grants;
        this.identity = identity;
        this.authentication = authentication;
        this.accesses = accesses;
        this.responses = responses;
        this.endpoints = endpoints;
        this.settings = settings;
        this.monitor = monitor;
        this.clock = clock;
    }

    /** Opens a grant for the signed {@code request}; the answer carries the link for the agent's wallet. */
    public JsonObject request(SignedRequest request) {
        if (!identity.onboarded()) {
            throw GateException.denied(503, "the catalog has no credentials of its own yet");
        }
        var body = JsonText.object(request.body()).orElseThrow(() -> GateException.invalidRequest("the body is not a JSON object"));
        var token = JsonText.object(body, "access_token")
                .filter(t -> !body.containsKey("credential_request"))
                .orElseThrow(() -> GateException.invalidRequest("only access_token requests are served"));
        var purposes = accesses.asked(token.get("access"));
        var client = authentication.newClient(body, request, endpoints.grant());
        var finish = InteractionRequest.parse(body, settings.httpsRequired());

        var now = clock.instant();
        var continueToken = Secrets.random();
        var grant = GateGrant.requested(settings.participantContextId(), client, purposes,
                GateGrant.Interaction.start(endpoints.grant(), finish, now), continueToken, now);
        var saved = grants.save(null, grant)
                .orElseThrow(() -> GateException.denied(500, "the grant could not be stored"));
        monitor.info("grant %s for %s requested by %s".formatted(saved.id(), purposes, client.displayName()));
        return responses.pending(saved, continueToken);
    }
}
