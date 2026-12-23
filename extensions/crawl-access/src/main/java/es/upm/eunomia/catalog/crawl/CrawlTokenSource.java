package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.gnap.GnapClient;
import es.upm.eunomia.catalog.gnap.GnapResponse;
import es.upm.eunomia.catalog.spi.CrawlAccess.State;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;

import java.time.Clock;
import java.time.Duration;
import java.util.function.Consumer;

/** The access token for each request to an agent, rotated with its management token before it expires. */
public class CrawlTokenSource {

    private final GnapClient client;
    private final CrawlGrantStore store;
    private final Consumer<CrawlTarget> newGrant;
    private final Monitor monitor;
    private final Clock clock;
    private final Duration refreshMargin;

    /** {@code newGrant} starts a grant in the background; {@code refreshMargin} is how long before expiry a token is rotated. */
    public CrawlTokenSource(GnapClient client, CrawlGrantStore store, Consumer<CrawlTarget> newGrant, Monitor monitor,
                            Clock clock, Duration refreshMargin) {
        this.client = client;
        this.store = store;
        this.newGrant = newGrant;
        this.monitor = monitor;
        this.clock = clock;
        this.refreshMargin = refreshMargin;
    }

    /**
     * The token held with the agent, rotated if it is about to expire. Without a usable grant it fails and starts one,
     * so the next crawl finds it.
     */
    public Result<String> token(CrawlTarget target) {
        var now = clock.instant();
        var grant = store.find(target.participantContextId(), target.did()).orElse(null);
        if (grant != null && grant.accessValid(now.plus(refreshMargin))) {
            return Result.success(grant.tokens().accessToken());
        }
        if (grant != null && grant.manageValid(now)) {
            var rotated = rotate(grant);
            if (rotated.succeeded()) {
                return rotated;
            }
            monitor.warning("GNAP token with %s not rotated: %s".formatted(target.did(), rotated.getFailureDetail()));
            // the management token is of no use any more: a new grant has to replace it
            grant = store.save(grant, grant.failed("rotation failed: " + rotated.getFailureDetail(), now)).orElse(grant);
        }
        newGrant.accept(target);
        return Result.failure("no GNAP token for %s (%s); a grant was requested".formatted(target.did(), describe(grant)));
    }

    private Result<String> rotate(CrawlGrant grant) {
        var response = client.rotate(grant.tokens().manageUri(), grant.tokens().manageToken());
        if (response.failed()) {
            return Result.failure(response.getFailureDetail());
        }
        if (response.getContent().kind() != GnapResponse.Kind.TOKEN) {
            return Result.failure("rotation answered " + response.getContent().kind());
        }
        var token = response.getContent().accessToken();
        if (store.save(grant, grant.approved(token, clock.instant())).isEmpty()) {
            return rotatedElsewhere(grant.target());
        }
        monitor.debug(() -> "GNAP token with %s rotated".formatted(grant.target().did()));
        return Result.success(token.value());
    }

    /** Another replica rotated at the same time: the agent honours only the newest token, the one it stored. */
    private Result<String> rotatedElsewhere(CrawlTarget target) {
        return store.find(target.participantContextId(), target.did())
                .filter(g -> g.accessValid(clock.instant()))
                .map(g -> Result.success(g.tokens().accessToken()))
                .orElseGet(() -> Result.failure("rotated concurrently"));
    }

    private static String describe(CrawlGrant grant) {
        return grant == null ? "none yet" : grant.state() == State.FAILED ? "failed: " + grant.error() : "expired or under way";
    }
}
