package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.gate.oid4vp.PresentationRequests;
import es.upm.eunomia.catalog.gate.oid4vp.PresentationVerifier;
import es.upm.eunomia.catalog.gate.oid4vp.StatusEntry;
import es.upm.eunomia.catalog.gnap.Secrets;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;

import java.security.MessageDigest;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;

/** Step 2: the agent's wallet reads what to present and presents it (OID4VP, response mode {@code direct_post}). */
public class PresentationService {

    private final GateGrantStore grants;
    private final PresentationRequests requests;
    private final PresentationVerifier verifier;
    private final FinishPush finish;
    private final GateEndpoints endpoints;
    private final GateSettings settings;
    private final Monitor monitor;
    private final Clock clock;

    PresentationService(GateGrantStore grants, PresentationRequests requests, PresentationVerifier verifier, FinishPush finish,
                        GateEndpoints endpoints, GateSettings settings, Monitor monitor, Clock clock) {
        this.grants = grants;
        this.requests = requests;
        this.verifier = verifier;
        this.finish = finish;
        this.endpoints = endpoints;
        this.settings = settings;
        this.monitor = monitor;
        this.clock = clock;
    }

    /** The signed request object of the interaction {@code state}; empty unless it still waits for its presentation. */
    public Optional<String> requestObject(String state, String walletNonce) {
        return awaiting(state)
                .filter(grant -> !grant.interaction().expired(clock.instant()))
                .map(grant -> requests.signed(new PresentationRequests.Request(settings.requiredTypes(),
                        grant.interaction().verificationNonce(), state, endpoints.presentation(state), walletNonce)));
    }

    /**
     * The wallet's answer. The outcome is stored first and pushed to the agent after: the agent continues from inside
     * that push, so nothing may be locked meanwhile.
     */
    public void present(String state, Map<String, String> form) {
        var grant = awaiting(state)
                .orElseThrow(() -> GateException.invalidRequest("no presentation is expected for this request"));
        if (grant.interaction().expired(clock.instant())) {
            reject(grant, "the interaction expired");
            throw GateException.invalidRequest("the interaction expired");
        }
        if (form.containsKey("error")) {
            reject(grant, "the holder refused: " + form.get("error"))
                    .ifPresent(rejected -> finish.rejected(rejected, "presentation refused by the holder"));
            return;
        }
        var verified = verify(grant, form.get("vp_token"));
        if (verified.failed()) {
            var reason = verified.getFailureDetail();
            monitor.warning("presentation for grant %s refused: %s".formatted(grant.id(), reason));
            reject(grant, reason).ifPresent(rejected -> finish.rejected(rejected, reason));
            throw GateException.invalidRequest(reason);
        }
        var now = clock.instant();
        var presentation = verified.getContent();
        var holder = new GateGrant.Holder(presentation.holderDid(), presentation.expiresAt(),
                StatusEntry.toJson(presentation.statusEntries()), now);
        var presented = grants.save(grant, grant.presented(holder, Secrets.random(), now))
                .orElseThrow(() -> GateException.changed("invalid_request"));
        monitor.info("%s presented for grant %s".formatted(holder.did(), grant.id()));
        finish.presented(presented);
    }

    private Optional<GateGrant> awaiting(String state) {
        return grants.findByVerificationState(state).filter(g -> g.state() == GateGrant.State.AWAITING_PRESENTATION);
    }

    /** Beyond the presentation itself: whoever presents must be who asked, and the same one as before when widening. */
    private Result<PresentationVerifier.Verified> verify(GateGrant grant, String vpToken) {
        var expected = new PresentationVerifier.Expectation(requests.clientId(), grant.interaction().verificationNonce(),
                settings.requiredTypes());
        return verifier.verify(vpToken, expected).compose(presentation -> {
            if (grant.holder().did() != null && !grant.holder().did().equals(presentation.holderDid())) {
                return Result.failure("a modification must be presented by the holder of the grant");
            }
            if (settings.holderBinding() && !signedByClient(grant, presentation)) {
                return Result.failure("the holder is not the client that asked for the grant");
            }
            return Result.success(presentation);
        });
    }

    private static boolean signedByClient(GateGrant grant, PresentationVerifier.Verified presentation) {
        var key = grant.client().key();
        return key.succeeded()
                && MessageDigest.isEqual(key.getContent().publicKey().getEncoded(), presentation.holderKey().getEncoded());
    }

    private Optional<GateGrant> reject(GateGrant grant, String reason) {
        return grants.save(grant, grant.rejected(reason, clock.instant()));
    }
}
