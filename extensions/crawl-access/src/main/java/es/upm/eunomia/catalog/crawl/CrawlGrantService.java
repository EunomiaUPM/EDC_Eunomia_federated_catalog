package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.gnap.GnapClient;
import es.upm.eunomia.catalog.spi.CrawlAccess;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.Executor;

/** What the participant registry can do with crawl grants: start, drop and look at them. */
public class CrawlGrantService implements CrawlAccess {

    private final CrawlGrantRequester requester;
    private final GnapClient client;
    private final CrawlGrantStore store;
    private final Executor executor;
    private final Monitor monitor;
    private final Clock clock;

    /** {@code executor} runs the grants, which wait for agent and wallet. */
    public CrawlGrantService(CrawlGrantRequester requester, GnapClient client, CrawlGrantStore store, Executor executor,
                             Monitor monitor, Clock clock) {
        this.requester = requester;
        this.client = client;
        this.store = store;
        this.executor = executor;
        this.monitor = monitor;
        this.clock = clock;
    }

    @Override
    public void request(String participantContextId, String did, String baseUrl, String dspUrl, Instant enrolledAt) {
        request(new CrawlTarget(participantContextId, did, baseUrl, dspUrl), enrolledAt);
    }

    /** Runs {@link CrawlGrantRequester#ensure} in the background; failures end in the log and in the grant. */
    void request(CrawlTarget target, Instant notBefore) {
        executor.execute(() -> {
            try {
                var result = requester.ensure(target, notBefore);
                if (result.failed()) {
                    monitor.warning("GNAP grant with %s failed: %s".formatted(target.did(), result.getFailureDetail()));
                }
            } catch (RuntimeException e) {
                monitor.severe("GNAP grant with %s failed".formatted(target.did()), e);
            }
        });
    }

    /** Without a live management token there is nothing to tell the agent: the grant is just forgotten. */
    @Override
    public Result<Void> revoke(String participantContextId, String did) {
        var grant = store.find(participantContextId, did).orElse(null);
        if (grant == null) {
            return Result.success();
        }
        if (grant.manageValid(clock.instant())) {
            var revoked = client.revoke(grant.tokens().manageUri(), grant.tokens().manageToken());
            if (revoked.failed()) {
                monitor.warning("GNAP token with %s not revoked: %s".formatted(did, revoked.getFailureDetail()));
                return revoked;
            }
        }
        store.delete(participantContextId, did);
        monitor.info("GNAP grant with %s dropped".formatted(did));
        return Result.success();
    }

    @Override
    public Optional<Status> status(String participantContextId, String did) {
        return store.find(participantContextId, did)
                .map(g -> new Status(g.state(), g.error(), g.updatedAt(), g.tokens().accessExpiresAt()));
    }
}
