package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.gnap.AccessRight;
import jakarta.json.Json;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** What an agent does with the tokens it got: read, rotate, revoke. */
class TokenManagementTest extends GateFixture {

    @Test
    void aReadTokenReadsUntilItExpires() {
        var token = approve(AccessRight.CATALOG, endpoints.federatedCatalog());

        assertThat(token.getJsonArray("access").getJsonObject(0).getString("type")).isEqualTo(AccessRight.CATALOG);
        assertThat(gate.readAccess().reader(token.getString("value"))).isPresent();
        verify(enrollments, never()).record(any());

        clock.advance(Duration.ofHours(2));
        assertThat(gate.readAccess().reader(token.getString("value"))).isEmpty();
    }

    @Test
    void rotatingReplacesBothTokens() {
        var token = approve(AccessRight.CATALOG, endpoints.federatedCatalog());

        var rotated = rotate(token).body().getJsonObject("access_token");

        assertThat(gate.readAccess().reader(token.getString("value"))).as("the old token").isEmpty();
        assertThat(gate.readAccess().reader(rotated.getString("value"))).as("the new token").isPresent();
        assertThat(rotated.getJsonObject("manage").getString("uri")).isEqualTo(token.getJsonObject("manage").getString("uri"));
        assertThat(rotate(token).status()).as("the old management token").isEqualTo(401);
    }

    @Test
    void revokingTheEnrollmentGrantWithdrawsTheAgent() {
        var token = approve(AccessRight.ENROLLMENT, endpoints.registry());

        assertThat(revoke(token).refused()).isFalse();

        verify(enrollments).withdrawByGrant(anyString(), eq("revoked by the agent"));
    }

    @Test
    void revokingOneOfTwoEnrollmentGrantsKeepsTheAgentEnrolled() {
        when(enrollments.rebind(anyString(), anyString(), any())).thenReturn(Result.success());
        var first = approve(AccessRight.ENROLLMENT, endpoints.registry());
        clock.advance(Duration.ofMinutes(1));
        approve(Json.createArrayBuilder().add(access(AccessRight.ENROLLMENT, endpoints.registry())).add(access(AccessRight.CATALOG, endpoints.federatedCatalog())));

        assertThat(revoke(first).refused()).isFalse();

        verify(enrollments).rebind(anyString(), anyString(), any());
        verify(enrollments, never()).withdrawByGrant(anyString(), anyString());
    }
}
