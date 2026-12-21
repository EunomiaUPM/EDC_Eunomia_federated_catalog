package es.upm.eunomia.catalog.webhook;

import java.nio.charset.StandardCharsets;

/**
 * Bodies as Heimdall (ymir-events) posts them: the default {@code envelope} format, trimmed to the fields read here.
 */
final class HeimdallEvents {

    static final String SECRET = "s3cr3t-shared-with-heimdall";
    static final String DID = "did:web:proveedor-a.org";
    static final String BASE_URL = "https://proveedor-a.org";
    static final String DSP_URL = "https://proveedor-a.org/api/dsp/2025-1";

    private HeimdallEvents() {
    }

    static byte[] participant(String action, String did, String baseUrl, String type) {
        return envelope("participants:" + action, """
                {"action":"%s","participant_id":"%s","participant_nick":"proveedor-a","participant_type":"%s",
                 "base_url":"%s","trust_status":"active"}""".formatted(action, did, type, baseUrl));
    }

    static byte[] registered(String did, String baseUrl) {
        return participant("registered", did, baseUrl, "Agent");
    }

    static byte[] vcStatus(String action, String holder) {
        return envelope("heimdall:vc_status:" + action, """
                {"credential_id":"urn:uuid:1","issuance_id":"g-1","vc_type":"DataspaceParticipantCredential",
                 "holder_did":"%s","subject_name":"proveedor-a","list_no":0,"idx":3}""".formatted(holder));
    }

    static byte[] envelope(String topic, String payload) {
        return """
                {"id":"urn:uuid:7b1c","spec_version":"2.0","timestamp":"2026-12-21T10:00:00Z","topic":"%s",
                 "event_type":"audit_lifecycle","severity":"info","schema_version":1,
                 "payload_type":"identity.participant.v1","payload":%s}""".formatted(topic, payload)
                .getBytes(StandardCharsets.UTF_8);
    }

    static String sign(byte[] body) {
        return HmacSignatureVerifier.signatureOf(SECRET, body);
    }
}
