package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.gate.oid4vp.StatusCheck;
import es.upm.eunomia.catalog.gate.oid4vp.StatusEntry;
import es.upm.eunomia.catalog.gnap.AccessRight;
import es.upm.eunomia.catalog.gnap.TestIdentity;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Grants end with their date or with the credential behind them. */
class GrantRevalidationTest extends GateFixture {

    @Test
    void aRevokedCredentialRevokesTheGrant() {
        var entry = new StatusEntry("did:web:authority", "revocation", "https://authority/status/1", 7);
        presentedBy(HOLDER, TestIdentity.identity().certificate().getPublicKey(), List.of(entry));
        var token = approve(AccessRight.CATALOG, endpoints.federatedCatalog());
        when(statusLists.check(entry)).thenReturn(StatusCheck.REVOKED);

        gate.revalidation().revalidate();

        assertThat(gate.readAccess().reader(token.getString("value"))).isEmpty();
    }

    @Test
    void anUncheckableStatusKeepsTheGrantWithinTheGrace() {
        var entry = new StatusEntry("did:web:authority", "revocation", "https://authority/status/1", 7);
        presentedBy(HOLDER, TestIdentity.identity().certificate().getPublicKey(), List.of(entry));
        var token = approve(AccessRight.CATALOG, endpoints.federatedCatalog());
        when(statusLists.check(entry)).thenReturn(StatusCheck.unknown("status list unreachable"));

        gate.revalidation().revalidate();

        assertThat(gate.readAccess().reader(token.getString("value"))).isPresent();
    }

    @Test
    void aStatusUncheckableForLongerThanTheGraceRevokesTheGrant() {
        var entry = new StatusEntry("did:web:authority", "revocation", "https://authority/status/1", 7);
        presentedBy(HOLDER, TestIdentity.identity().certificate().getPublicKey(), List.of(entry));
        approve(AccessRight.ENROLLMENT, endpoints.registry());
        when(statusLists.check(entry)).thenReturn(StatusCheck.unknown("status list unreachable"));
        clock.advance(Duration.ofHours(25));

        gate.revalidation().revalidate();

        verify(enrollments).withdrawByGrant(anyString(), eq("credential status list unreachable"));
    }

    @Test
    void anEnrollmentGrantThatEndsWithdrawsTheAgent() {
        approve(AccessRight.ENROLLMENT, endpoints.registry());
        clock.advance(Duration.ofDays(91));

        gate.revalidation().revalidate();

        verify(enrollments).withdrawByGrant(anyString(), eq("expired"));
    }
}
