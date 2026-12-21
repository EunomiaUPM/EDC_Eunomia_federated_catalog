package es.upm.eunomia.catalog.gnap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class FafnirWalletTest {

    private final RecordingServer fafnir = new RecordingServer();
    private final FafnirWallet wallet = new FafnirWallet(RecordingServer.httpClient(), fafnir.url("/"));

    @AfterEach
    void stop() {
        fafnir.close();
    }

    @Test
    void keepsTheDefaultDidOfAWalletAlreadySetUp() {
        fafnir.answer("GET", "/dids/default", 200, "{\"did\":\"did:jwk:abc\",\"default\":true}");

        assertThat(wallet.ensureIdentity("k", "PEM", "CERT").getContent()).isEqualTo("did:jwk:abc");
        assertThat(fafnir.requests).hasSize(1);
    }

    @Test
    void registersKeyAndDidInAnEmptyWallet() {
        fafnir.answer("POST", "/keys/new", 201, "{\"id\":\"k\",\"alias\":\"base\",\"kty\":\"RSA\"}");
        fafnir.answer("POST", "/dids/new", 201, "{\"did\":\"did:jwk:new\",\"default\":true}");

        assertThat(wallet.ensureIdentity("k", "PEM", "CERT").getContent()).isEqualTo("did:jwk:new");
        assertThat(fafnir.requests.get(1).text()).isEqualTo("{\"id\":\"k\",\"alias\":\"base\",\"pem\":\"PEM\"}");
        assertThat(fafnir.requests.get(2).text())
                .isEqualTo("{\"alias\":\"base\",\"builder\":{\"Jwk\":{\"pem\":\"PEM\"}},\"keys\":[\"k\"],\"cert\":\"CERT\"}");
    }

    @Test
    void tellsWhetherAValidCredentialIsHeld() {
        fafnir.answer("GET", "/vcs/all", 200, """
                [{"vc_type":"DataSpaceParticipant","valid_until":"2026-01-01T00:00:00Z"},
                 {"vc_type":"Other","valid_until":"2030-01-01T00:00:00Z"}]""");

        assertThat(wallet.holdsCredential("DataSpaceParticipant", Instant.parse("2025-06-01T00:00:00Z")).getContent()).isTrue();
        assertThat(wallet.holdsCredential("DataSpaceParticipant", Instant.parse("2026-06-01T00:00:00Z")).getContent()).isFalse();
    }

    @Test
    void passesOfferAndPresentationRequestToTheWallet() {
        fafnir.answer("POST", "/oid4vci", 200, null);
        fafnir.answer("POST", "/oid4vp", 200, "null");

        assertThat(wallet.receiveCredential("offer://x").succeeded()).isTrue();
        assertThat(fafnir.last().text()).isEqualTo("{\"uri\":\"offer://x\"}");
        assertThat(wallet.present("openid4vp://y").succeeded()).isTrue();
        assertThat(fafnir.last().text()).isEqualTo("{\"uri\":\"openid4vp://y\"}");
    }

    @Test
    void reportsWalletErrors() {
        fafnir.answer("POST", "/oid4vp", 500, "{\"message\":\"no matching credential\"}");

        assertThat(wallet.present("openid4vp://y").getFailureDetail()).contains("500", "no matching credential");
    }
}
