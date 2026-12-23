package es.upm.eunomia.catalog.registry;

import es.upm.eunomia.catalog.spi.CrawlAccess;
import org.eclipse.edc.crawler.spi.TargetNode;
import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;

import java.util.List;
import java.util.Set;

/**
 * What the crawler may visit: a node in EDC's {@link TargetNodeDirectory} and a crawl grant (G2) per active enrollment.
 * It only follows the enrollments, so it can always be rebuilt from them.
 */
public class CrawlTargets {

    private final TargetNodeDirectory directory;
    private final CrawlAccess crawlAccess;
    private final Monitor monitor;
    private final String protocol;

    /** {@code protocol}: the DSP profile the crawler speaks to the agents. */
    public CrawlTargets(TargetNodeDirectory directory, CrawlAccess crawlAccess, Monitor monitor, String protocol) {
        this.directory = directory;
        this.crawlAccess = crawlAccess;
        this.monitor = monitor;
        this.protocol = protocol;
    }

    /** Puts an active enrollment in the directory and asks the agent for the grant; both only if missing. */
    void add(Enrollment enrollment) {
        var consent = enrollment.consent();
        var name = consent.displayName() != null ? consent.displayName() : consent.did();
        var node = new TargetNode(name, consent.did(), consent.did(), enrollment.dspUrl(), consent.participantContextId(), List.of(protocol));
        if (!directory.getAll(consent.participantContextId()).contains(node)) {
            directory.insert(node);
        }
        crawlAccess.request(consent.participantContextId(), consent.did(), consent.origin(), enrollment.dspUrl(), enrollment.enrolledAt());
    }

    /** Stops crawling the agent but keeps the grant: a new one replaces it if the agent comes back elsewhere. */
    void suspend(String participantContextId, String did) {
        directory.remove(participantContextId, did);
    }

    /** Stops crawling the agent and gives its grant back; fails while the agent cannot be told, to be retried. */
    Result<Void> remove(Enrollment enrollment) {
        directory.remove(enrollment.participantContextId(), enrollment.did());
        return crawlAccess.revoke(enrollment.participantContextId(), enrollment.did());
    }

    /** Drops the nodes of anyone not in {@code enrolled}, such as those the former Heimdall webhook wrote. */
    void retain(String participantContextId, Set<String> enrolled) {
        for (var node : directory.getAll(participantContextId)) {
            if (!enrolled.contains(node.id())) {
                directory.remove(participantContextId, node.id());
                monitor.info("Node %s dropped from the directory: no current enrollment".formatted(node.id()));
            }
        }
    }
}
