package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.gnap.AccessRight;
import es.upm.eunomia.catalog.gnap.TestIdentity;
import jakarta.json.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** An agent asks for more on the grant it already has. */
class GrantWideningTest extends GateFixture {

    @Test
    void anEnrolledAgentWidensItsGrantToReadWithANewPresentation() {
        var enrolled = approve(Json.createArrayBuilder().add(access(AccessRight.ENROLLMENT, endpoints.registry())));
        assertThat(gate.readAccess().reader(enrolled.getJsonObject("access_token").getString("value"))).isEmpty();

        var widening = modify(enrolled, Json.createArrayBuilder()
                .add(access(AccessRight.ENROLLMENT, endpoints.registry()))
                .add(access(AccessRight.DATASET, endpoints.federatedDatasets()))).body();
        present(state(widening), Map.of("vp_token", "{}"));
        var widened = continueWith(widening, pushes.get(pushes.size() - 1).getString("interact_ref"));

        assertThat(widened.status()).isEqualTo(200);
        var token = widened.body().getJsonObject("access_token");
        assertThat(token.getJsonArray("access")).hasSize(2);
        assertThat(token.getJsonObject("manage").getString("uri"))
                .isEqualTo(enrolled.getJsonObject("access_token").getJsonObject("manage").getString("uri"));
        assertThat(gate.readAccess().reader(token.getString("value"))).isPresent();
        verify(enrollments, times(1)).record(any());
    }

    @Test
    void aFailedWideningLeavesTheEnrollmentAsItWas() {
        var enrolled = approve(Json.createArrayBuilder().add(access(AccessRight.ENROLLMENT, endpoints.registry())));
        var widening = modify(enrolled, Json.createArrayBuilder()
                .add(access(AccessRight.ENROLLMENT, endpoints.registry()))
                .add(access(AccessRight.CATALOG, endpoints.federatedCatalog()))).body();
        presentedBy("did:web:someone.else", TestIdentity.identity().certificate().getPublicKey(), List.of());

        assertThat(present(state(widening), Map.of("vp_token", "{}")).status()).isEqualTo(400);

        verify(enrollments, never()).withdrawByGrant(anyString(), anyString());
        var rotated = rotate(enrolled.getJsonObject("access_token"));
        assertThat(rotated.status()).as("the enrollment grant still works").isEqualTo(200);
    }

    @Test
    void aModificationCannotNarrowTheGrant() {
        var both = approve(Json.createArrayBuilder()
                .add(access(AccessRight.ENROLLMENT, endpoints.registry()))
                .add(access(AccessRight.CATALOG, endpoints.federatedCatalog())));

        var narrowed = modify(both, Json.createArrayBuilder().add(access(AccessRight.CATALOG, endpoints.federatedCatalog())));

        assertThat(narrowed.status()).isEqualTo(400);
    }
}
