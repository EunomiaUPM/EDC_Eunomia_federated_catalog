package es.upm.eunomia.catalog.gui;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StaticAssetsTest {

    private final StaticAssets assets = of(Map.of(
            "catalog-gui/index.html", "<html>app</html>",
            "catalog-gui/assets/index-abc.js", "console.log(1)",
            "catalog-gui/favicon.svg", "<svg/>"));

    @Test
    void servesFilesWithTheirType() {
        var js = assets.resolve("assets/index-abc.js").orElseThrow();
        assertThat(new String(js.bytes(), StandardCharsets.UTF_8)).isEqualTo("console.log(1)");
        assertThat(js.contentType()).startsWith("text/javascript");
        assertThat(js.immutable()).isTrue();

        var svg = assets.resolve("/favicon.svg").orElseThrow();
        assertThat(svg.contentType()).isEqualTo("image/svg+xml");
        assertThat(svg.immutable()).isFalse();
    }

    @Test
    void appRoutesGetTheIndex() {
        for (var route : new String[]{"", "/", "catalog", "catalog/participant/ZGlkOmp3aw/dataset/urn:dataset:1", "datasets"}) {
            var page = assets.resolve(route).orElseThrow();
            assertThat(new String(page.bytes(), StandardCharsets.UTF_8)).isEqualTo("<html>app</html>");
            assertThat(page.contentType()).startsWith("text/html");
        }
    }

    @Test
    void missingFilesAreNotServedAsThePage() {
        assertThat(assets.resolve("assets/missing.js")).isEmpty();
        assertThat(assets.resolve("robots.txt")).isEmpty();
    }

    @Test
    void refusesPathsOutOfTheConsole() {
        assertThat(assets.resolve("../META-INF/services/x")).isEmpty();
        assertThat(assets.resolve("assets/..%2f..%2fsecret")).isEmpty();
        assertThat(assets.resolve("a\\b")).isEmpty();
        // leading slashes are trimmed: it stays a route of the console, not a file outside it
        assertThat(new String(assets.resolve("//etc/passwd").orElseThrow().bytes(), StandardCharsets.UTF_8))
                .isEqualTo("<html>app</html>");
        assertThat(assets.resolve("assets//x.js")).isEmpty();
    }

    @Test
    void knowsWhetherTheConsoleIsBundled() {
        assertThat(assets.bundled()).isTrue();
        assertThat(of(Map.of()).bundled()).isFalse();
    }

    private static StaticAssets of(Map<String, String> files) {
        return new StaticAssets(path -> {
            var content = files.get(path);
            return content == null ? null : (InputStream) new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
        });
    }
}
