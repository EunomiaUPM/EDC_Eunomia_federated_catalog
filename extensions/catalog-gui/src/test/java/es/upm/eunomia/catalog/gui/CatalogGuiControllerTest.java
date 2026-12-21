package es.upm.eunomia.catalog.gui;

import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.monitor.Monitor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CatalogGuiControllerTest {

    private final EdcHttpClient http = mock(EdcHttpClient.class);
    private final StaticAssets assets = new StaticAssets(path -> path.equals("catalog-gui/index.html")
            ? (InputStream) new ByteArrayInputStream("<html/>".getBytes(StandardCharsets.UTF_8)) : null);

    private CatalogGuiController controller(String authority) {
        return new CatalogGuiController(assets, http, "http://127.0.0.1:8181/api/management/", () -> "secret-key",
                authority, "did:jwk:fc", mock(Monitor.class));
    }

    @Test
    void readsTheCacheWithTheManagementKey() throws IOException {
        when(http.execute(any(Request.class))).thenAnswer(i -> answer(i.getArgument(0), 200, "[{\"@id\":\"urn:catalog:1\"}]"));

        var response = controller(null).catalogs("{\"@type\":\"QuerySpec\"}".getBytes(StandardCharsets.UTF_8));

        var sent = ArgumentCaptor.forClass(Request.class);
        verify(http).execute(sent.capture());
        assertThat(sent.getValue().url().toString()).isEqualTo("http://127.0.0.1:8181/api/management/v4/catalogs/request");
        assertThat(sent.getValue().header("x-api-key")).isEqualTo("secret-key");
        assertThat(sent.getValue().method()).isEqualTo("POST");
        var buffer = new Buffer();
        sent.getValue().body().writeTo(buffer);
        assertThat(buffer.readUtf8()).isEqualTo("{\"@type\":\"QuerySpec\"}");
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(new String((byte[]) response.getEntity(), StandardCharsets.UTF_8)).contains("urn:catalog:1");
    }

    @Test
    void passesTheStatusOfTheManagementApiOn() throws IOException {
        when(http.execute(any(Request.class))).thenAnswer(i -> answer(i.getArgument(0), 401, "{}"));
        assertThat(controller(null).catalogs(new byte[0]).getStatus()).isEqualTo(401);
    }

    @Test
    void refusesLargeQueries() {
        assertThat(controller(null).catalogs(new byte[CatalogGuiController.MAX_QUERY_BYTES + 1]).getStatus()).isEqualTo(413);
    }

    @Test
    void answers502WhenAnUpstreamIsDown() throws IOException {
        when(http.execute(any(Request.class))).thenThrow(new IOException("connection refused"));
        assertThat(controller("http://127.0.0.1:1500").authority().getStatus()).isEqualTo(502);
    }

    @Test
    void readsTheAuthorityParticipantsWithoutCredentials() throws IOException {
        when(http.execute(any(Request.class))).thenAnswer(i -> answer(i.getArgument(0), 200, "[]"));

        assertThat(controller("http://127.0.0.1:1500/").authority().getStatus()).isEqualTo(200);

        var sent = ArgumentCaptor.forClass(Request.class);
        verify(http).execute(sent.capture());
        assertThat(sent.getValue().url().toString()).isEqualTo("http://127.0.0.1:1500/.well-known/federated-catalog");
        assertThat(sent.getValue().header("x-api-key")).isNull();
    }

    @Test
    void withoutAuthorityTheParticipantListIsMissing() {
        assertThat(controller(null).authority().getStatus()).isEqualTo(404);
    }

    @Test
    void givesItsDidToTheConsole() {
        assertThat(controller(null).config().getEntity()).isEqualTo("{\"participantId\":\"did:jwk:fc\"}");
    }

    @Test
    void servesTheConsoleAndItsRoutes() {
        var page = controller(null).asset("catalog/participant/x");
        assertThat(page.getStatus()).isEqualTo(200);
        assertThat(page.getHeaderString("Cache-Control")).isEqualTo("no-cache");
        assertThat(controller(null).asset("assets/missing.js").getStatus()).isEqualTo(404);
    }

    @Test
    void saysSoWhenTheConsoleIsNotBuilt() {
        var empty = new CatalogGuiController(new StaticAssets(p -> null), http, "http://x", () -> null, null, "", mock(Monitor.class));
        assertThat(empty.root().getStatus()).isEqualTo(404);
        assertThat(empty.root().getEntity().toString()).contains("npm run build");
    }

    private static Response answer(Request request, int code, String body) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("")
                .body(ResponseBody.create(body, MediaType.get("application/json"))).build();
    }
}
