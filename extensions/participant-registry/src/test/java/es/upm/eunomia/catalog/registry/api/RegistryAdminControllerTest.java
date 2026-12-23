package es.upm.eunomia.catalog.registry.api;

import es.upm.eunomia.catalog.registry.Enrollment;
import es.upm.eunomia.catalog.registry.EnrollmentService;
import es.upm.eunomia.catalog.spi.Consent;
import es.upm.eunomia.catalog.spi.FederatedCatalogView;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RegistryAdminControllerTest {

    private static final String DID = "did:web:a";
    private final EnrollmentService enrollments = mock(EnrollmentService.class);
    private final RegistryAdminController controller = new RegistryAdminController(mock(FederatedCatalogView.class), enrollments, "ctx");

    @Test
    void theOperatorWithdrawsAnAgent() {
        var enrollment = enrolled();
        when(enrollments.withdrawByOperator(enrollment, "withdrawn by the operator")).thenReturn(Result.success());

        assertThat(controller.withdraw(DID).getStatus()).isEqualTo(204);
    }

    @Test
    void aWithdrawalTheAgentHasNotHeardIsPending() {
        var enrollment = enrolled();
        when(enrollments.withdrawByOperator(enrollment, "withdrawn by the operator")).thenReturn(Result.failure("agent \"down\""));

        var answer = controller.withdraw(DID);

        assertThat(answer.getStatus()).isEqualTo(202);
        assertThat(answer.getEntity()).isEqualTo("{\"pending\":\"agent \\\"down\\\"\"}");
    }

    @Test
    void anUnknownAgentIsNotFound() {
        when(enrollments.find("ctx", DID)).thenReturn(Optional.empty());

        assertThat(controller.withdraw(DID).getStatus()).isEqualTo(404);
    }

    private Enrollment enrolled() {
        var now = Instant.parse("2026-12-23T10:00:00Z");
        var enrollment = new Enrollment(new Consent("ctx", DID, "A", "https://a.example", "grant-1", null), Enrollment.State.ACTIVE,
                "https://a.example/dsp", null, now, new Enrollment.LastCrawl(null, null), now, 1);
        when(enrollments.find("ctx", DID)).thenReturn(Optional.of(enrollment));
        return enrollment;
    }
}
