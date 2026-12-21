package es.upm.eunomia.catalog.gnap;

import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GnapCallbackControllerTest {

    private final GnapGrantService grants = mock(GnapGrantService.class);
    private final GnapCallbackController controller = new GnapCallbackController(grants, mock(Monitor.class));

    @Test
    void answers200OnceTheGrantIsContinued() {
        when(grants.onCallback(eq("id-1"), any())).thenReturn(Result.success());

        assertThat(controller.finish("id-1", bytes("{\"interact_ref\":\"r\",\"hash\":\"h\"}")).getStatus()).isEqualTo(200);
    }

    @Test
    void answers404ForAnUnknownGrantAnd400ForAWrongOne() {
        when(grants.onCallback(eq("nope"), any())).thenReturn(Result.failure("unknown grant"));
        when(grants.onCallback(eq("id-1"), any())).thenReturn(Result.failure("hash mismatch"));

        assertThat(controller.finish("nope", bytes("{}")).getStatus()).isEqualTo(404);
        assertThat(controller.finish("id-1", bytes("{}")).getStatus()).isEqualTo(400);
    }

    @Test
    void answers400ToWhatIsNotJson() {
        assertThat(controller.finish("id-1", bytes("not json")).getStatus()).isEqualTo(400);
        verifyNoInteractions(grants);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
