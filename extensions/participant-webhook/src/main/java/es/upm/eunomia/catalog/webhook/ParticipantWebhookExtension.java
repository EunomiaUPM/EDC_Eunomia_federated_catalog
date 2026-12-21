package es.upm.eunomia.catalog.webhook;

import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.runtime.metamodel.annotation.Configuration;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.runtime.metamodel.annotation.Settings;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;
import org.eclipse.edc.web.spi.configuration.PortMapping;
import org.eclipse.edc.web.spi.configuration.PortMappingRegistry;

import static org.eclipse.edc.spi.system.ServiceExtensionContext.ANONYMOUS_PARTICIPANT;

/**
 * Registers and unregisters crawl targets from Heimdall participant events.
 * <p>
 * Uses the {@link TargetNodeDirectory} the runtime already provides (the SQL one with the SQL BOM) and serves the
 * webhook on its own web context, {@value #CONTEXT}. No API key authentication is configured for that context:
 * the controller checks Heimdall's HMAC signature instead.
 */
@Extension(ParticipantWebhookExtension.NAME)
public class ParticipantWebhookExtension implements ServiceExtension {

    public static final String NAME = "Heimdall participant webhook";
    public static final String CONTEXT = "webhook";
    static final int DEFAULT_PORT = 8383;
    static final String DEFAULT_PATH = "/webhook";
    static final String DSP_2025_1 = "2025-1";
    static final String DSP_HTTP_2025_1 = "dataspace-protocol-http:2025-1";

    @Setting(key = "edc.catalog.webhook.secret.alias",
            description = "Vault alias of the HMAC-SHA256 secret shared with the Heimdall subscription")
    private String secretAlias;

    @Setting(key = "edc.catalog.webhook.dsp.https.required", defaultValue = "true",
            description = "Reject agents whose base URL or DSP endpoint is not https")
    private boolean httpsRequired;

    @Setting(key = "edc.participant.id", defaultValue = ANONYMOUS_PARTICIPANT,
            description = "Participant id of this catalog; the participant context when edc.participant.context.id is unset")
    private String participantId;

    @Setting(key = "edc.participant.context.id", required = false,
            description = "Participant context whose directory receives the nodes")
    private String participantContextId;

    @Configuration
    private WebhookApiConfiguration apiConfiguration;

    @Inject
    private WebService webService;

    @Inject
    private PortMappingRegistry portMappingRegistry;

    @Inject
    private TargetNodeDirectory directory;

    @Inject
    private Vault vault;

    @Inject
    private EdcHttpClient httpClient;

    @Inject
    private Monitor monitor;

    @Inject(required = false)
    private ParticipantLifecycleListener lifecycleListener;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        var contextId = participantContextId != null ? participantContextId : participantId;
        var log = monitor.withPrefix("ParticipantWebhook");

        portMappingRegistry.register(new PortMapping(CONTEXT, apiConfiguration.port(), apiConfiguration.path()));
        var verifier = new HmacSignatureVerifier(() -> vault.resolveSecret(secretAlias));
        var resolver = new DspEndpointResolver(httpClient, DSP_2025_1);
        webService.registerResource(CONTEXT, new ParticipantWebhookController(directory, verifier, resolver, log,
                contextId, DSP_HTTP_2025_1, httpsRequired, participantId,
                lifecycleListener != null ? lifecycleListener : ParticipantLifecycleListener.NOOP));

        if (!verifier.hasSecret()) {
            log.warning("Secret '%s' is not in the vault yet: events are refused until it is".formatted(secretAlias));
        }
        log.info("Listening on port %d, path %s/participants/events, for participant context %s"
                .formatted(apiConfiguration.port(), apiConfiguration.path(), contextId));
    }

    @Settings
    record WebhookApiConfiguration(
            @Setting(key = "web.http." + CONTEXT + ".port", defaultValue = DEFAULT_PORT + "",
                    description = "Port of the Heimdall webhook context")
            int port,
            @Setting(key = "web.http." + CONTEXT + ".path", defaultValue = DEFAULT_PATH,
                    description = "Path of the Heimdall webhook context")
            String path
    ) {
    }
}
