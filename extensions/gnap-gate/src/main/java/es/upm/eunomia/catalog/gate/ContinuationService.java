package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.Instants;
import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.common.Urls;
import es.upm.eunomia.catalog.gate.oid4vp.DidResolver;
import es.upm.eunomia.catalog.gnap.Secrets;
import es.upm.eunomia.catalog.gnap.httpsig.SignedRequest;
import es.upm.eunomia.catalog.spi.Consent;
import es.upm.eunomia.catalog.spi.EnrollmentLifecycle;
import jakarta.json.JsonObject;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.transaction.spi.TransactionContext;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.Executor;

/**
 * Step 3: the agent continues its grant (RFC 9635, section 5). After a presentation, a {@code POST} issues the tokens
 * and, if it asked for it, enrolls the agent; on an approved grant, a {@code PATCH} asks for more.
 */
public class ContinuationService {

    private final GateGrantStore grants;
    private final EnrollmentLifecycle enrollments;
    private final ClientAuthentication authentication;
    private final AccessPolicy accesses;
    private final TokenIssuer tokens;
    private final GrantResponses responses;
    private final GateEndpoints endpoints;
    private final GateSettings settings;
    private final TransactionContext transactions;
    private final Executor executor;
    private final Monitor monitor;
    private final Clock clock;

    ContinuationService(GateGrantStore grants, EnrollmentLifecycle enrollments, ClientAuthentication authentication,
                        AccessPolicy accesses, TokenIssuer tokens, GrantResponses responses, GateEndpoints endpoints,
                        GateSettings settings, TransactionContext transactions, Executor executor, Monitor monitor, Clock clock) {
        this.grants = grants;
        this.enrollments = enrollments;
        this.authentication = authentication;
        this.accesses = accesses;
        this.tokens = tokens;
        this.responses = responses;
        this.endpoints = endpoints;
        this.settings = settings;
        this.transactions = transactions;
        this.executor = executor;
        this.monitor = monitor;
        this.clock = clock;
    }

    /** Approves a presented grant: {@code interact_ref} shows that the agent received the outcome. */
    public JsonObject continueGrant(String continueId, SignedRequest request) {
        var grant = authenticated(continueId, request);
        var interactRef = JsonText.object(request.body()).map(body -> body.getString("interact_ref", null)).orElse(null);
        if (grant.state() != GateGrant.State.PRESENTED || !Secrets.same(interactRef, grant.interaction().interactRef())) {
            throw GateException.invalidContinuation("nothing to continue with this interaction reference");
        }
        var now = clock.instant();
        var expiresAt = expiry(grant, now);
        var issued = tokens.issue(grant, expiresAt, now);
        var continueToken = Secrets.random();
        var approved = approve(grant, grant.approved(issued.stored(), continueToken, now), expiresAt);
        monitor.info("grant %s approved for %s: %s".formatted(grant.id(), grant.holder().did(), grant.requested()));
        return responses.approved(approved, continueToken, issued, now);
    }

    /**
     * Asks for more on an approved grant, as ds-protocol agents widen the one they keep per peer. It takes a new
     * presentation by the same holder; meanwhile, and if that fails, the grant stays as it was. To have less, the
     * agent revokes it and asks again.
     */
    public JsonObject modify(String continueId, SignedRequest request) {
        var grant = authenticated(continueId, request);
        if (grant.state() != GateGrant.State.APPROVED) {
            throw GateException.invalidContinuation("only an approved grant with no interaction open can be modified");
        }
        var body = JsonText.object(request.body()).orElse(null);
        var purposes = accesses.asked(JsonText.object(body, "access_token").map(token -> token.get("access")).orElse(null));
        if (!purposes.containsAll(grant.purposes())) {
            throw GateException.invalidRequest("a modification cannot narrow the grant; revoke it instead");
        }
        var finish = InteractionRequest.parse(body, settings.httpsRequired());
        var now = clock.instant();
        var continueToken = Secrets.random();
        var interaction = GateGrant.Interaction.start(grant.interaction().grantEndpoint(), finish, now);
        var modified = grants.save(grant, grant.modified(purposes, interaction, continueToken, now))
                .orElseThrow(() -> GateException.changed("invalid_continuation"));
        monitor.info("grant %s of %s asks for %s".formatted(grant.id(), grant.holder().did(), purposes));
        return responses.pending(modified, continueToken);
    }

    private GateGrant authenticated(String continueId, SignedRequest request) {
        var grant = grants.findByContinueId(continueId)
                .orElseThrow(() -> GateException.unknown("invalid_continuation", "unknown continuation"));
        authentication.require(grant, grant.continuation().tokenHash(), request, endpoints.continuation(continueId));
        return grant;
    }

    /**
     * When the grant ends, never after the credential behind it. Widening keeps the end it had, unless it adds the
     * enrollment, which lasts on its own.
     */
    private Instant expiry(GateGrant grant, Instant now) {
        var previous = grant.tokens().manageExpiresAt();
        var lifetime = grant.requested().contains(Purpose.ENROLL) ? settings.enrollmentLifetime() : settings.readLifetime();
        var end = previous != null && !grant.startsEnrollment() ? previous : now.plus(lifetime);
        return Instants.earliest(end, grant.holder().credentialExpiresAt());
    }

    /** Stores the approval and the consent it carries together, or neither; the registry follows it up afterwards. */
    private GateGrant approve(GateGrant grant, GateGrant approved, Instant expiresAt) {
        var saved = transactions.execute(() -> {
            if (grant.startsEnrollment()) {
                var recorded = enrollments.record(consent(grant, expiresAt));
                if (recorded.failed()) {
                    throw GateException.denied(400, recorded.getFailureDetail());
                }
            }
            return grants.save(grant, approved).orElseThrow(() -> GateException.denied(400, "the grant changed meanwhile"));
        });
        if (grant.startsEnrollment()) {
            executor.execute(() -> enrollments.activate(grant.participantContextId(), grant.holder().did()));
        }
        return saved;
    }

    private static Consent consent(GateGrant grant, Instant expiresAt) {
        return new Consent(grant.participantContextId(), grant.holder().did(), grant.client().displayName(), origin(grant),
                grant.id(), expiresAt);
    }

    /**
     * Where the agent is looked up: the domain of a did:web, which only its controller serves; a did:jwk names no
     * place, so where its agent received the push.
     */
    private static String origin(GateGrant grant) {
        var did = grant.holder().did();
        return did.startsWith(DidResolver.WEB) ? DidResolver.webOrigin(did) : Urls.origin(grant.interaction().finishUri());
    }
}
