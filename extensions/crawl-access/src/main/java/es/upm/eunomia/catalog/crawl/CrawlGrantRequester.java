package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.common.Urls;
import es.upm.eunomia.catalog.gnap.AccessRight;
import es.upm.eunomia.catalog.gnap.GateDiscovery;
import es.upm.eunomia.catalog.gnap.GnapClient;
import es.upm.eunomia.catalog.gnap.GnapResponse;
import es.upm.eunomia.catalog.spi.CrawlAccess.State;
import es.upm.eunomia.catalog.spi.CredentialWallet;
import jakarta.json.Json;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Asks an agent for access to its DSP catalog and has the wallet present the catalog's credential. The grant is stored
 * before each step that leaves the process, so one replica runs it and a restart finds how far it got.
 */
public class CrawlGrantRequester {

    private final GnapClient client;
    private final GateDiscovery gates;
    private final CredentialWallet wallet;
    private final CrawlGrantStore store;
    private final GrantOutcomes outcomes;
    private final Monitor monitor;
    private final Clock clock;
    private final String callbackUrl;
    private final Duration retryAfter;

    /** {@code callbackUrl}: public URL the agents post to; {@code retryAfter}: when an unanswered grant is given up. */
    public CrawlGrantRequester(GnapClient client, GateDiscovery gates, CredentialWallet wallet, CrawlGrantStore store,
                               Monitor monitor, Clock clock, String callbackUrl, Duration retryAfter) {
        this.client = client;
        this.gates = gates;
        this.wallet = wallet;
        this.store = store;
        this.outcomes = new GrantOutcomes(store, monitor, clock);
        this.monitor = monitor;
        this.clock = clock;
        this.callbackUrl = Urls.trimSlash(callbackUrl);
        this.retryAfter = retryAfter;
    }

    /**
     * Runs a grant with the agent unless there is a usable one or another one is under way. Returns once the agent
     * answered: approved at once, or waiting for its callback. A grant for another endpoint, or from before
     * {@code notBefore} (the enrollment it serves; null for any), is not reused: a new consent needs a new grant.
     */
    public Result<Void> ensure(CrawlTarget target, Instant notBefore) {
        var now = clock.instant();
        var current = store.find(target.participantContextId(), target.did()).orElse(null);
        if (current != null) {
            if (!serves(current, target, notBefore)) {
                discard(current, now);
            } else if (usable(current, now) || underWay(current, now)) {
                return Result.success();
            }
        }
        var gateUrl = gates.find(target.baseUrl());
        var fresh = CrawlGrant.requested(target, gateUrl, UUID.randomUUID().toString(), UUID.randomUUID().toString(), now);
        var claimed = store.save(current, fresh);
        if (claimed.isEmpty()) {
            return Result.success(); // another replica started it
        }
        monitor.info("GNAP grant with %s requested at %s".formatted(target.did(), gateUrl));
        return request(claimed.get());
    }

    private static boolean serves(CrawlGrant grant, CrawlTarget target, Instant notBefore) {
        return target.dspUrl().equals(grant.target().dspUrl()) && (notBefore == null || !grant.updatedAt().isBefore(notBefore));
    }

    private static boolean usable(CrawlGrant grant, Instant now) {
        return grant.accessValid(now) || grant.manageValid(now);
    }

    private boolean underWay(CrawlGrant grant, Instant now) {
        return grant.state() == State.PENDING && grant.updatedAt().plus(retryAfter).isAfter(now);
    }

    /** Gives back a token that is about to be replaced; the new grant goes on even if the agent does not hear. */
    private void discard(CrawlGrant grant, Instant now) {
        if (!grant.manageValid(now)) {
            return;
        }
        var revoked = client.revoke(grant.tokens().manageUri(), grant.tokens().manageToken());
        if (revoked.failed()) {
            monitor.warning("GNAP token with %s for %s not revoked before a new grant: %s"
                    .formatted(grant.target().did(), grant.target().dspUrl(), revoked.getFailureDetail()));
        }
    }

    private Result<Void> request(CrawlGrant grant) {
        var datasets = Json.createArrayBuilder()
                .add(AccessRight.of(AccessRight.DATASET, grant.target().dspUrl() + "/catalog/datasets")).build();
        var response = client.requestAccess(grant.gateUrl(), datasets, callbackUrl + "/" + grant.interaction().callbackId(),
                grant.interaction().clientNonce());
        if (response.failed()) {
            return outcomes.fail(grant, response.getFailureDetail());
        }
        var answer = response.getContent();
        return switch (answer.kind()) {
            case TOKEN -> outcomes.approve(grant, answer.accessToken());
            case PENDING -> present(grant, answer);
            case PROCESSING -> store.save(grant, grant.waiting(null, answer.continuation(), clock.instant())).isPresent()
                    ? Result.success() : Result.failure(GrantOutcomes.CHANGED);
            default -> outcomes.fail(grant, "unexpected answer " + answer.kind());
        };
    }

    private Result<Void> present(CrawlGrant grant, GnapResponse answer) {
        if (answer.oid4vpUri() == null || answer.asNonce() == null) {
            return outcomes.fail(grant, "the peer asked for no OID4VP presentation");
        }
        // stored before the wallet presents: the agent calls back as soon as it has verified the presentation
        var waiting = store.save(grant, grant.waiting(answer.asNonce(), answer.continuation(), clock.instant()));
        if (waiting.isEmpty()) {
            return Result.failure(GrantOutcomes.CHANGED);
        }
        var presented = wallet.present(answer.oid4vpUri());
        if (presented.failed()) {
            return notPresented(waiting.get(), "the wallet did not present: " + presented.getFailureDetail());
        }
        monitor.info("GNAP grant with %s: credential presented, waiting for the peer".formatted(grant.target().did()));
        return Result.success();
    }

    /** The callback may have closed the grant while the wallet was presenting: only an open one fails. */
    private Result<Void> notPresented(CrawlGrant waiting, String error) {
        var latest = store.find(waiting.target().participantContextId(), waiting.target().did()).orElse(waiting);
        return latest.state() == State.PENDING ? outcomes.fail(latest, error) : Result.failure(error);
    }
}
