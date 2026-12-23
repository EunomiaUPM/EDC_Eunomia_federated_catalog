package es.upm.eunomia.catalog.registry;

import org.eclipse.edc.crawler.spi.event.TargetNodeCrawled;
import org.eclipse.edc.spi.event.Event;
import org.eclipse.edc.spi.event.EventEnvelope;
import org.eclipse.edc.spi.event.EventSubscriber;
import org.eclipse.edc.spi.monitor.Monitor;

/** Notes each visit of EDC's crawler on the enrollment it belongs to; the node id is the agent's DID. */
class CrawlRecorder implements EventSubscriber {

    private final EnrollmentService enrollments;
    private final String participantContextId;
    private final Monitor monitor;

    CrawlRecorder(EnrollmentService enrollments, String participantContextId, Monitor monitor) {
        this.enrollments = enrollments;
        this.participantContextId = participantContextId;
        this.monitor = monitor;
    }

    /** Never throws: the crawler publishes the event in the middle of its work. */
    @Override
    public <E extends Event> void on(EventEnvelope<E> envelope) {
        if (envelope.getPayload() instanceof TargetNodeCrawled crawled) {
            try {
                enrollments.crawled(participantContextId, crawled.getNodeId(), crawled.isSuccess(), crawled.getErrorMessage());
            } catch (RuntimeException e) {
                monitor.warning("crawl record failed: " + e.getMessage());
            }
        }
    }
}
