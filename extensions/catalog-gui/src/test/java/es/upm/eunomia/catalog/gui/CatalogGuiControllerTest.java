package es.upm.eunomia.catalog.gui;

import org.eclipse.edc.spi.monitor.Monitor;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class CatalogGuiControllerTest {

    private final StaticAssets assets = new StaticAssets(path -> path.equals("catalog-gui/index.html")
            ? (InputStream) new ByteArrayInputStream("<html/>".getBytes(StandardCharsets.UTF_8)) : null);

    private CatalogGuiController controller() {
        return new CatalogGuiController(assets, () -> "{\"participants\":[]}", () -> "{\"enrollments\":[]}",
                () -> "{\"grants\":[]}", () -> "did:jwk:fc", mock(Monitor.class));
    }

    @Test
    void servesTheFederationUncached() {
        var response = controller().federation();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getEntity()).isEqualTo("{\"participants\":[]}");
        assertThat(response.getHeaderString("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void answers503WhenTheFederationCannotBeRead() {
        Supplier<String> down = () -> {
            throw new IllegalStateException("cache down");
        };
        var failing = new CatalogGuiController(assets, down, down, down, () -> "", mock(Monitor.class));

        assertThat(failing.federation().getStatus()).isEqualTo(503);
        assertThat(failing.registry().getStatus()).isEqualTo(503);
        assertThat(failing.grants().getStatus()).isEqualTo(503);
    }

    @Test
    void servesTheRegistryAndTheGrantsUncached() {
        var registry = controller().registry();
        var grants = controller().grants();

        assertThat(registry.getEntity()).isEqualTo("{\"enrollments\":[]}");
        assertThat(grants.getEntity()).isEqualTo("{\"grants\":[]}");
        assertThat(registry.getHeaderString("Cache-Control")).isEqualTo("no-store");
        assertThat(grants.getHeaderString("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void givesItsDidToTheConsole() {
        assertThat(controller().config().getEntity()).isEqualTo("{\"participantId\":\"did:jwk:fc\"}");
    }

    @Test
    void servesTheConsoleAndItsRoutes() {
        var page = controller().asset("catalog/participant/x");
        assertThat(page.getStatus()).isEqualTo(200);
        assertThat(page.getHeaderString("Cache-Control")).isEqualTo("no-cache");
        assertThat(controller().asset("assets/missing.js").getStatus()).isEqualTo(404);
    }

    @Test
    void saysSoWhenTheConsoleIsNotBuilt() {
        var empty = new CatalogGuiController(new StaticAssets(p -> null), () -> "{}", () -> "{}", () -> "{}", () -> "",
                mock(Monitor.class));
        assertThat(empty.root().getStatus()).isEqualTo(404);
        assertThat(empty.root().getEntity().toString()).contains("npm run build");
    }
}
