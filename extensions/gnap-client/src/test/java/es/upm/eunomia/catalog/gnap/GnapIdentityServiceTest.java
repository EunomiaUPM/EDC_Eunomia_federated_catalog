package es.upm.eunomia.catalog.gnap;

import org.eclipse.edc.crawler.spi.TargetNode;
import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.spi.iam.TokenParameters;
import org.eclipse.edc.spi.iam.TokenRepresentation;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GnapIdentityServiceTest {

    private final GnapGrantService grants = mock(GnapGrantService.class);
    private final TargetNodeDirectory directory = mock(TargetNodeDirectory.class);
    private final GnapIdentityService identityService = new GnapIdentityService(grants, directory);

    @Test
    void givesTheCounterPartyTokenAsBearer() {
        when(directory.getAll("ctx")).thenReturn(List.of(
                new TargetNode("did:jwk:p", "did:jwk:p", "did:jwk:p", "http://127.0.0.1:1200/dsp/current/", "ctx", List.of("dsp"))));
        when(grants.token("ctx", "did:jwk:p", "http://127.0.0.1:1200", "http://127.0.0.1:1200/dsp/current")).thenReturn(Result.success("tok"));

        var token = identityService.obtainClientCredentials("ctx", TokenParameters.Builder.newInstance().claims("aud", "did:jwk:p").build());

        assertThat(token.getContent().getToken()).isEqualTo("Bearer tok");
    }

    @Test
    void anUnknownCounterPartyStillGetsItsStoredToken() {
        when(directory.getAll("ctx")).thenReturn(List.of());
        when(grants.token("ctx", "did:jwk:p", null, null)).thenReturn(Result.failure("no GNAP grant"));

        var token = identityService.obtainClientCredentials("ctx", TokenParameters.Builder.newInstance().claims("aud", "did:jwk:p").build());

        assertThat(token.failed()).isTrue();
        verify(grants).token("ctx", "did:jwk:p", null, null);
    }

    @Test
    void needsAnAudience() {
        assertThat(identityService.obtainClientCredentials("ctx", TokenParameters.Builder.newInstance().build()).failed()).isTrue();
    }

    @Test
    void verifiesNoIncomingToken() {
        assertThat(identityService.verifyJwtToken("ctx", TokenRepresentation.Builder.newInstance().token("x").build(), null).failed()).isTrue();
    }
}
