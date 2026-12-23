package es.upm.eunomia.catalog.identity;

import es.upm.eunomia.catalog.spi.PublicContext;
import org.eclipse.edc.runtime.metamodel.annotation.Configuration;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.runtime.metamodel.annotation.Settings;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.jetty.JettyService;
import org.eclipse.edc.web.spi.configuration.PortMapping;
import org.eclipse.edc.web.spi.configuration.PortMappingRegistry;
import org.eclipse.jetty.server.HttpConnectionFactory;

/**
 * Opens the public web context, {@value PublicContext#NAME}: the gate, the OID4VP verifier, the federated read and the
 * callback of the catalog's own grants are served there, protected by GNAP and not by the Management API key.
 */
@Extension(PublicContextExtension.NAME)
public class PublicContextExtension implements ServiceExtension {

    public static final String NAME = "Public GNAP context";
    static final int DEFAULT_PORT = 8383;
    static final String DEFAULT_PATH = "/";

    @Configuration
    private PublicContextConfiguration configuration;
    @Inject
    private PortMappingRegistry portMappings;
    @Inject
    private JettyService jetty;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        portMappings.register(new PortMapping(PublicContext.NAME, configuration.port(), configuration.path()));
        jetty.addConnectorConfigurationCallback(connector -> {
            var http = connector.getConnectionFactory(HttpConnectionFactory.class);
            if (PublicContext.NAME.equals(connector.getName()) && http != null) {
                http.getHttpConfiguration().addCustomizer(new SingleContentTypeCustomizer());
            }
        });
    }

    @Settings
    record PublicContextConfiguration(
            @Setting(key = "web.http." + PublicContext.NAME + ".port", defaultValue = DEFAULT_PORT + "",
                    description = "Port of the public GNAP context (gate, verifier and callbacks)")
            int port,
            @Setting(key = "web.http." + PublicContext.NAME + ".path", defaultValue = DEFAULT_PATH,
                    description = "Path of the public GNAP context")
            String path
    ) {
    }
}
