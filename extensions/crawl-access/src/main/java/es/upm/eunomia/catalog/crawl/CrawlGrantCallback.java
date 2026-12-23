package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.gnap.GnapClient;
import es.upm.eunomia.catalog.gnap.GnapResponse;
import es.upm.eunomia.catalog.gnap.InteractionHash;
import es.upm.eunomia.catalog.gnap.Secrets;
import jakarta.json.JsonObject;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.spi.result.ServiceResult;

import java.time.Clock;

/** Ends the interaction of a grant when the agent calls back, and collects the token. */
public class CrawlGrantCallback {

    private final GnapClient client;
    private final CrawlGrantStore store;
    private final GrantOutcomes outcomes;

    public CrawlGrantCallback(GnapClient client, CrawlGrantStore store, Monitor monitor, Clock clock) {
        this.client = client;
        this.store = store;
        this.outcomes = new GrantOutcomes(store, monitor, clock);
    }

    /**
     * Takes the {@code interact_ref} and {@code hash}, or {@code rejected}, posted for {@code callbackId}. Fails as not
     * found for an unknown grant and as a bad request for anything that does not end this interaction.
     */
    public ServiceResult<Void> finish(String callbackId, JsonObject body) {
        var grant = store.findByCallbackId(callbackId).orElse(null);
        if (grant == null) {
            return ServiceResult.notFound("unknown grant");
        }
        if (!grant.awaitsCallback()) {
            return ServiceResult.badRequest("grant not waiting for an interaction");
        }
        if (body.containsKey("rejected")) {
            outcomes.fail(grant, "the peer rejected the presentation: " + body.getString("rejected", "?"));
            return ServiceResult.success();
        }
        var interactRef = body.getString("interact_ref", null);
        var hash = body.getString("hash", null);
        if (interactRef == null || hash == null) {
            return ServiceResult.badRequest("callback without interact_ref and hash");
        }
        var interaction = grant.interaction();
        var expected = InteractionHash.compute(InteractionHash.DEFAULT_METHOD, interaction.clientNonce(),
                interaction.serverNonce(), interactRef, grant.gateUrl());
        if (!Secrets.same(expected, hash)) {
            outcomes.fail(grant, "callback hash mismatch");
            return ServiceResult.badRequest("hash mismatch");
        }
        var collected = collect(grant, interactRef);
        return collected.succeeded() ? ServiceResult.success() : ServiceResult.badRequest(collected.getFailureDetail());
    }

    private Result<Void> collect(CrawlGrant grant, String interactRef) {
        var response = client.continueGrant(grant.interaction().continueUri(), grant.interaction().continueToken(), interactRef);
        if (response.failed()) {
            return outcomes.fail(grant, response.getFailureDetail());
        }
        if (response.getContent().kind() != GnapResponse.Kind.TOKEN) {
            return outcomes.fail(grant, "continuation answered " + response.getContent().kind());
        }
        return outcomes.approve(grant, response.getContent().accessToken());
    }
}
