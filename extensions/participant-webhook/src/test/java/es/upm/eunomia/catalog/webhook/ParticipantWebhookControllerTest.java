package es.upm.eunomia.catalog.webhook;

import org.eclipse.edc.crawler.spi.TargetNode;
import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.persistence.EdcPersistenceException;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static es.upm.eunomia.catalog.webhook.HeimdallEvents.BASE_URL;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.DID;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.DSP_URL;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.SECRET;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.envelope;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.participant;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.registered;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.sign;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.vcStatus;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ParticipantWebhookControllerTest {

    private static final String CONTEXT_ID = "did:web:federated-catalog.org";
    private static final String PROTOCOL = "dataspace-protocol-http:2025-1";

    private final TargetNodeDirectory directory = mock();
    private final DspEndpointResolver resolver = mock();
    private final Monitor monitor = mock();
    private final ParticipantLifecycleListener listener = mock();
    private ParticipantWebhookController controller;

    @BeforeEach
    void setUp() {
        controller = controller(true);
        when(resolver.resolve(BASE_URL)).thenReturn(Result.success(DSP_URL));
    }

    @Test
    void registersTheAgentWithAllSixFields() {
        var body = registered(DID, BASE_URL);

        var response = controller.receive(sign(body), null, "urn:uuid:1", body);

        assertThat(response.getStatus()).isEqualTo(204);
        verify(directory).insert(new TargetNode(DID, DID, DID, DSP_URL, CONTEXT_ID, List.of(PROTOCOL)));
        verify(monitor).info(contains("participants:registered for " + DID + ": registered at " + DSP_URL));
    }

    @Test
    void rejectsAnInvalidSignatureWithoutTouchingTheDirectory() {
        var body = registered(DID, BASE_URL);

        var response = controller.receive(HmacSignatureVerifier.signatureOf("another-secret", body), null, "1", body);

        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(directory, resolver);
    }

    @Test
    void rejectsAMissingSignature() {
        var response = controller.receive(null, null, "1", registered(DID, BASE_URL));

        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(directory, resolver);
    }

    @Test
    void rejectsABodyChangedAfterSigning() {
        var signature = sign(registered(DID, BASE_URL));

        var response = controller.receive(signature, null, "1", registered("did:web:intruso.org", BASE_URL));

        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(directory);
    }

    @Test
    void repeatedRegistrationWritesTheSameNodeAgain() {
        var body = registered(DID, BASE_URL);
        var updated = participant("updated", DID, BASE_URL, "Agent");

        assertThat(controller.receive(sign(body), null, "1", body).getStatus()).isEqualTo(204);
        assertThat(controller.receive(sign(body), null, "1", body).getStatus()).isEqualTo(204);
        assertThat(controller.receive(sign(updated), null, "2", updated).getStatus()).isEqualTo(204);

        // same id and participant context: the directory updates the existing entry
        verify(directory, times(3)).insert(new TargetNode(DID, DID, DID, DSP_URL, CONTEXT_ID, List.of(PROTOCOL)));
    }

    @Test
    void removesARevokedParticipant() {
        when(directory.remove(CONTEXT_ID, DID)).thenReturn(new TargetNode(DID, DID, DID, DSP_URL, CONTEXT_ID, List.of(PROTOCOL)));
        var body = participant("revoked", DID, BASE_URL, "Agent");

        var response = controller.receive(sign(body), null, "1", body);

        assertThat(response.getStatus()).isEqualTo(204);
        verify(directory).remove(CONTEXT_ID, DID);
        verify(monitor).info(contains("participants:revoked for " + DID + ": removed"));
    }

    @Test
    void removingAnUnknownNodeIsNotAnError() {
        when(directory.remove(CONTEXT_ID, DID)).thenReturn(null);
        var body = participant("removed", DID, BASE_URL, "Agent");

        var response = controller.receive(sign(body), null, "1", body);

        assertThat(response.getStatus()).isEqualTo(204);
        verify(monitor).info(contains("not in the directory"));
    }

    @Test
    void removesTheHolderOfARevokedOrSuspendedCredential() {
        var revoked = vcStatus("revoke", DID);
        var suspended = vcStatus("suspend", DID);

        assertThat(controller.receive(sign(revoked), null, "1", revoked).getStatus()).isEqualTo(204);
        assertThat(controller.receive(sign(suspended), null, "2", suspended).getStatus()).isEqualTo(204);

        verify(directory, times(2)).remove(CONTEXT_ID, DID);
    }

    @Test
    void trustUpdatedFollowsTheTrustStatus() {
        var active = envelope("participants:trust_updated",
                "{\"participant_id\":\"%s\",\"participant_type\":\"Agent\",\"base_url\":\"%s\",\"trust_status\":\"active\"}".formatted(DID, BASE_URL));
        var distrusted = envelope("participants:trust_updated",
                "{\"participant_id\":\"%s\",\"trust_status\":\"untrusted\"}".formatted(DID));

        controller.receive(sign(active), null, "1", active);
        controller.receive(sign(distrusted), null, "2", distrusted);

        verify(directory).insert(any());
        verify(directory).remove(CONTEXT_ID, DID);
    }

    @Test
    void ignoresAnUnknownTopic() {
        var body = envelope("identity:grant:finalized", "{\"grant_id\":\"g-1\"}");

        var response = controller.receive(sign(body), null, "1", body);

        assertThat(response.getStatus()).isEqualTo(204);
        verifyNoInteractions(directory, resolver);
        verify(monitor).info(contains("identity:grant:finalized"));
    }

    @Test
    void ignoresParticipantsThatAreNotAgents() {
        var body = participant("registered", "did:web:autoridad.org", "https://autoridad.org", "Authority");

        var response = controller.receive(sign(body), null, "1", body);

        assertThat(response.getStatus()).isEqualTo(204);
        verifyNoInteractions(directory, resolver);
    }

    @Test
    void readsTheTopicFromTheHeaderWhenOnlyThePayloadIsSent() {
        var body = ("{\"action\":\"registered\",\"participant_id\":\"%s\",\"participant_type\":\"Agent\",\"base_url\":\"%s\"}"
                .formatted(DID, BASE_URL)).getBytes(StandardCharsets.UTF_8);

        var response = controller.receive(sign(body), "participants:registered", "1", body);

        assertThat(response.getStatus()).isEqualTo(204);
        verify(directory).insert(new TargetNode(DID, DID, DID, DSP_URL, CONTEXT_ID, List.of(PROTOCOL)));
    }

    @Test
    void answersBadGatewayWhenTheDspEndpointCannotBeResolved() {
        when(resolver.resolve(BASE_URL)).thenReturn(Result.failure("connection refused"));
        var body = registered(DID, BASE_URL);

        var response = controller.receive(sign(body), null, "1", body);

        assertThat(response.getStatus()).isEqualTo(502);
        verifyNoInteractions(directory);
    }

    @Test
    void rejectsPlainHttpWhenHttpsIsRequired() {
        var body = registered(DID, "http://proveedor-a.org");

        var response = controller.receive(sign(body), null, "1", body);

        assertThat(response.getStatus()).isEqualTo(422);
        verifyNoInteractions(directory, resolver);
    }

    @Test
    void rejectsAnHttpDspEndpointBehindAnHttpsBase() {
        when(resolver.resolve(BASE_URL)).thenReturn(Result.success("http://proveedor-a.org/dsp/current"));
        var body = registered(DID, BASE_URL);

        assertThat(controller.receive(sign(body), null, "1", body).getStatus()).isEqualTo(422);
        verifyNoInteractions(directory);
    }

    @Test
    void acceptsPlainHttpWhenAllowed() {
        var lenient = controller(false);
        when(resolver.resolve("http://provider:1200")).thenReturn(Result.success("http://provider:1200/dsp/current"));
        var body = registered(DID, "http://provider:1200");

        assertThat(lenient.receive(sign(body), null, "1", body).getStatus()).isEqualTo(204);
        verify(directory).insert(new TargetNode(DID, DID, DID, "http://provider:1200/dsp/current", CONTEXT_ID, List.of(PROTOCOL)));
    }

    @Test
    void rejectsMalformedEvents() {
        var notJson = "not json".getBytes(StandardCharsets.UTF_8);
        var noDid = envelope("participants:revoked", "{\"action\":\"revoked\"}");
        var noBaseUrl = envelope("participants:registered", "{\"participant_id\":\"%s\",\"participant_type\":\"Agent\"}".formatted(DID));

        assertThat(controller.receive(sign(notJson), null, "1", notJson).getStatus()).isEqualTo(400);
        assertThat(controller.receive(sign(noDid), null, "2", noDid).getStatus()).isEqualTo(400);
        assertThat(controller.receive(sign(noBaseUrl), null, "3", noBaseUrl).getStatus()).isEqualTo(400);
        verifyNoInteractions(directory);
    }

    @Test
    void answersServiceUnavailableWithoutSecret() {
        var withoutSecret = new ParticipantWebhookController(directory, new HmacSignatureVerifier(() -> null), resolver,
                monitor, CONTEXT_ID, PROTOCOL, true);
        var body = registered(DID, BASE_URL);

        assertThat(withoutSecret.receive(sign(body), null, "1", body).getStatus()).isEqualTo(503);
        verifyNoInteractions(directory);
    }

    @Test
    void answersServerErrorWhenTheDirectoryFails() {
        doThrow(new EdcPersistenceException("database down")).when(directory).insert(any());
        var body = registered(DID, BASE_URL);

        assertThat(controller.receive(sign(body), null, "1", body).getStatus()).isEqualTo(500);
    }

    @Test
    void neverLogsTheBodyOrTheSignature() {
        var body = registered(DID, BASE_URL);
        var signature = sign(body);

        controller.receive(signature, null, "1", body);
        controller.receive("sha256=00", null, "2", body);

        var logged = mockingDetails(monitor).getInvocations().stream()
                .flatMap(invocation -> Arrays.stream(invocation.getArguments()))
                .map(String::valueOf)
                .toList();
        assertThat(logged).noneMatch(line -> line.contains(signature) || line.contains("sha256=00")
                || line.contains("participant_nick") || line.contains(SECRET));
    }

    @Test
    void tellsTheListenerAboutEveryDirectoryChange() {
        var added = registered(DID, BASE_URL);
        var revoked = vcStatus("revoke", DID);

        controller.receive(sign(added), null, "1", added);
        controller.receive(sign(revoked), null, "2", revoked);

        verify(listener).registered(CONTEXT_ID, DID, BASE_URL, DSP_URL);
        verify(listener).unregistered(CONTEXT_ID, DID);
    }

    @Test
    void doesNotTellTheListenerWhatDidNotReachTheDirectory() {
        when(resolver.resolve(BASE_URL)).thenReturn(Result.failure("down"));
        var body = registered(DID, BASE_URL);

        controller.receive(sign(body), null, "1", body);

        verifyNoInteractions(listener);
    }

    @Test
    void ignoresEventsAboutThisCatalog() {
        var self = new ParticipantWebhookController(directory, new HmacSignatureVerifier(() -> SECRET), resolver, monitor,
                CONTEXT_ID, PROTOCOL, false, DID, listener);
        var added = registered(DID, BASE_URL);
        var revoked = vcStatus("revoke", DID);

        assertThat(self.receive(sign(added), null, "1", added).getStatus()).isEqualTo(204);
        assertThat(self.receive(sign(revoked), null, "2", revoked).getStatus()).isEqualTo(204);

        verifyNoInteractions(directory, resolver, listener);
        verify(monitor, times(2)).info(contains("ignored, it is this catalog"));
    }

    private ParticipantWebhookController controller(boolean httpsRequired) {
        return new ParticipantWebhookController(directory, new HmacSignatureVerifier(() -> SECRET), resolver, monitor,
                CONTEXT_ID, PROTOCOL, httpsRequired, "did:jwk:this-catalog", listener);
    }
}
