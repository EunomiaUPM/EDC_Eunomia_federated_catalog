package es.upm.eunomia.catalog.crawl;

import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.ServiceResult;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CrawlCallbackControllerTest {

    private final CrawlGrantCallback callback = mock(CrawlGrantCallback.class);
    private final CrawlCallbackController controller = new CrawlCallbackController(callback, mock(Monitor.class));

    @Test
    void answers200OnceTheGrantIsContinued() {
        when(callback.finish(eq("id-1"), any())).thenReturn(ServiceResult.success());

        assertThat(controller.finish("id-1", bytes("{\"interact_ref\":\"r\",\"hash\":\"h\"}")).getStatus()).isEqualTo(200);
    }

    @Test
    void answers404ForAnUnknownGrantAnd400ForAWrongOne() {
        when(callback.finish(eq("nope"), any())).thenReturn(ServiceResult.notFound("unknown grant"));
        when(callback.finish(eq("id-1"), any())).thenReturn(ServiceResult.badRequest("hash mismatch"));

        assertThat(controller.finish("nope", bytes("{}")).getStatus()).isEqualTo(404);
        assertThat(controller.finish("id-1", bytes("{}")).getStatus()).isEqualTo(400);
    }

    @Test
    void answers400ToWhatIsNotJson() {
        assertThat(controller.finish("id-1", bytes("not json")).getStatus()).isEqualTo(400);
        verifyNoInteractions(callback);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
