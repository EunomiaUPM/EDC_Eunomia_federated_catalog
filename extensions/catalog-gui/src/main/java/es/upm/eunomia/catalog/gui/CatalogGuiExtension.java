package es.upm.eunomia.catalog.gui;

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

import java.util.function.Supplier;

import static org.eclipse.edc.spi.system.ServiceExtensionContext.ANONYMOUS_PARTICIPANT;

/**
 * Serves the web console of the catalog (gui/) at the root of its own web context, {@value #CONTEXT}.
 * <p>
 * The context has no authentication: it shows the cached catalogs, read-only, to whoever reaches its port. Keep the
 * port private or put it behind a proxy that authenticates when that is not wanted.
 */
@Extension(CatalogGuiExtension.NAME)
public class CatalogGuiExtension implements ServiceExtension {

    public static final String NAME = "Federated Catalog web console";
    public static final String CONTEXT = "gui";
    static final int DEFAULT_PORT = 8080;
    static final String DEFAULT_PATH = "/";

    @Setting(key = "edc.catalog.gui.management.url", required = false,
            description = "Management API base the console reads the cache from; defaults to this runtime's "
                    + "(http://127.0.0.1:{web.http.management.port}{web.http.management.path})")
    private String managementUrl;

    @Setting(key = "edc.catalog.gui.authority.url", required = false,
            description = "Authority (Heimdall) whose participant list gives names; defaults to edc.catalog.gnap.authority.url")
    private String authorityUrl;

    @Setting(key = "edc.catalog.gnap.authority.url", required = false, description = "See edc.catalog.gui.authority.url")
    private String gnapAuthorityUrl;

    @Setting(key = "edc.participant.id", defaultValue = ANONYMOUS_PARTICIPANT,
            description = "This catalog's DID, left out of the console's participant list")
    private String participantId;

    @Configuration
    private GuiApiConfiguration apiConfiguration;

    @Inject
    private WebService webService;

    @Inject
    private PortMappingRegistry portMappingRegistry;

    @Inject
    private EdcHttpClient httpClient;

    @Inject
    private Vault vault;

    @Inject
    private Monitor monitor;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        var log = monitor.withPrefix("CatalogGui");
        var config = context.getConfig();
        var management = managementUrl != null ? managementUrl
                : "http://127.0.0.1:%d%s".formatted(config.getInteger("web.http.management.port", 8181),
                config.getString("web.http.management.path", "/api/management"));
        var authority = authorityUrl != null ? authorityUrl : gnapAuthorityUrl;
        var keyValue = config.getString("web.http.management.auth.key", null);
        var keyAlias = config.getString("web.http.management.auth.key.alias", null);
        Supplier<String> key = () -> keyValue != null ? keyValue : keyAlias != null ? vault.resolveSecret(keyAlias) : null;

        var assets = StaticAssets.fromClasspath();
        portMappingRegistry.register(new PortMapping(CONTEXT, apiConfiguration.port(), apiConfiguration.path()));
        webService.registerResource(CONTEXT, new CatalogGuiController(assets, httpClient, management, key, authority,
                participantId, log));

        if (!assets.bundled()) {
            log.warning("The console is not in this build (no catalog-gui/index.html on the classpath)");
        }
        log.info("Console on port %d, path %s, reading %s%s".formatted(apiConfiguration.port(), apiConfiguration.path(),
                management, authority == null ? " (no authority: participants shown by DID)" : " and " + authority));
    }

    @Settings
    record GuiApiConfiguration(
            @Setting(key = "web.http." + CONTEXT + ".port", defaultValue = DEFAULT_PORT + "",
                    description = "Port of the web console")
            int port,
            @Setting(key = "web.http." + CONTEXT + ".path", defaultValue = DEFAULT_PATH,
                    description = "Path of the web console")
            String path
    ) {
    }
}
