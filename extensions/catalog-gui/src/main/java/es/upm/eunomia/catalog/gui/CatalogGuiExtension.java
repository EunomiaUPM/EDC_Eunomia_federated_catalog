package es.upm.eunomia.catalog.gui;

import es.upm.eunomia.catalog.spi.CatalogIdentity;
import es.upm.eunomia.catalog.spi.FederatedCatalogView;
import es.upm.eunomia.catalog.spi.GateGrantsView;
import org.eclipse.edc.runtime.metamodel.annotation.Configuration;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.runtime.metamodel.annotation.Settings;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;
import org.eclipse.edc.web.spi.configuration.PortMapping;
import org.eclipse.edc.web.spi.configuration.PortMappingRegistry;

/**
 * Serves the web console of the catalog (gui/) at the root of its own web context, {@value #CONTEXT}.
 * <p>
 * The context has no authentication: it shows the enrolled agents and their cached catalogs, every enrollment and the
 * grants the gate received (who enrolled or reads, and how it stands), read-only, to whoever reaches its port, without
 * the read grant (G3) the public context asks for. It is off unless
 * {@code edc.catalog.gui.enabled} is set: turn it on only on a private network or behind a proxy that authenticates.
 */
@Extension(CatalogGuiExtension.NAME)
public class CatalogGuiExtension implements ServiceExtension {

    public static final String NAME = "Federated Catalog web console";
    public static final String CONTEXT = "gui";
    static final int DEFAULT_PORT = 8080;
    static final String DEFAULT_PATH = "/";

    @Setting(key = "edc.catalog.gui.enabled", defaultValue = "false",
            description = "Serve the unauthenticated console; only on a private network or behind an authenticating proxy")
    private boolean enabled;

    @Configuration
    private GuiApiConfiguration apiConfiguration;

    @Inject
    private WebService webService;

    @Inject
    private PortMappingRegistry portMappingRegistry;

    @Inject
    private FederatedCatalogView federatedCatalog;

    @Inject
    private GateGrantsView grants;

    @Inject
    private CatalogIdentity identity;

    @Inject
    private Monitor monitor;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        var log = monitor.withPrefix("CatalogGui");
        if (!enabled) {
            log.info("Console off (edc.catalog.gui.enabled=false)");
            return;
        }
        var assets = StaticAssets.fromClasspath();
        portMappingRegistry.register(new PortMapping(CONTEXT, apiConfiguration.port(), apiConfiguration.path()));
        webService.registerResource(CONTEXT, new CatalogGuiController(assets, () -> federatedCatalog.catalog().toString(),
                () -> federatedCatalog.enrollments().toString(), () -> grants.latest().toString(), identity::did, log));

        if (!assets.bundled()) {
            log.warning("The console is not in this build (no catalog-gui/index.html on the classpath)");
        }
        log.info("Console on port %d, path %s".formatted(apiConfiguration.port(), apiConfiguration.path()));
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
