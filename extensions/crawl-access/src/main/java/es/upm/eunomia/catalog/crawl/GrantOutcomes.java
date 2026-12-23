package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.gnap.GnapResponse;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;

import java.time.Clock;

/** Writes how a grant request ended. */
class GrantOutcomes {

    static final String CHANGED = "grant changed meanwhile";

    private final CrawlGrantStore store;
    private final Monitor monitor;
    private final Clock clock;

    GrantOutcomes(CrawlGrantStore store, Monitor monitor, Clock clock) {
        this.store = store;
        this.monitor = monitor;
        this.clock = clock;
    }

    Result<Void> approve(CrawlGrant grant, GnapResponse.AccessToken token) {
        if (store.save(grant, grant.approved(token, clock.instant())).isEmpty()) {
            return Result.failure(CHANGED);
        }
        monitor.info("GNAP grant with %s approved, token valid for %s s".formatted(grant.target().did(), token.expiresIn()));
        return Result.success();
    }

    /** Always a failure, for the caller to return. */
    Result<Void> fail(CrawlGrant grant, String error) {
        store.save(grant, grant.failed(error, clock.instant()));
        return Result.failure(error);
    }
}
