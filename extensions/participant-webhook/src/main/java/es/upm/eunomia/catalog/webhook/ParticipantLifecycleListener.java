package es.upm.eunomia.catalog.webhook;

/**
 * Told when the webhook has added a participant to the directory or removed it, after the directory change.
 * <p>
 * Optional service: another extension (the GNAP client) provides it to obtain or drop the access it needs to crawl
 * the participant. Implementations must return quickly and never throw: the webhook answers Heimdall after calling
 * them, so slow work goes to a background task.
 */
public interface ParticipantLifecycleListener {

    ParticipantLifecycleListener NOOP = new ParticipantLifecycleListener() {
        @Override
        public void registered(String participantContextId, String did, String baseUrl, String dspUrl) {
        }

        @Override
        public void unregistered(String participantContextId, String did) {
        }
    };

    void registered(String participantContextId, String did, String baseUrl, String dspUrl);

    void unregistered(String participantContextId, String did);
}
