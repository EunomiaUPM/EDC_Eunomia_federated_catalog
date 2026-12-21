package es.upm.eunomia.catalog.webhook;

import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;

/**
 * A Heimdall event reduced to what the directory needs: what to do, with which participant.
 * <p>
 * Heimdall (ymir-events) posts either the whole envelope ({@code topic} + {@code payload}) or only the payload,
 * with the topic in the {@code X-Event-Topic} header. Topics handled:
 * <ul>
 *     <li>{@code participants:registered}, {@code participants:updated}: register the agent</li>
 *     <li>{@code participants:trust_updated}: register if {@code trust_status} is {@code active}, unregister otherwise</li>
 *     <li>{@code participants:revoked}, {@code participants:removed}: unregister</li>
 *     <li>{@code heimdall:vc_status:revoke}, {@code heimdall:vc_status:suspend}: unregister the credential holder</li>
 * </ul>
 * Anything else, and participants that are not agents, is ignored.
 */
public record ParticipantEvent(String topic, Action action, String did, String baseUrl) {

    public enum Action { REGISTER, UNREGISTER, IGNORE }

    static final String AGENT = "Agent";
    static final String ACTIVE = "active";

    /**
     * Reads an event from the request body, either an envelope or a bare payload.
     *
     * @param body        the parsed JSON body
     * @param topicHeader the {@code X-Event-Topic} header, used when the body is a bare payload
     * @throws IllegalArgumentException if a handled topic lacks the participant DID
     */
    public static ParticipantEvent from(JsonObject body, String topicHeader) {
        var envelope = body.containsKey("payload") && body.get("payload").getValueType() == JsonValue.ValueType.OBJECT;
        var payload = envelope ? body.getJsonObject("payload") : body;
        var topic = envelope ? string(body, "topic") : null;
        if (topic == null) {
            topic = topicHeader;
        }
        if (topic == null) {
            return new ParticipantEvent(null, Action.IGNORE, null, null);
        }
        return switch (topic) {
            case "participants:registered", "participants:updated" -> register(topic, payload);
            case "participants:trust_updated" -> ACTIVE.equalsIgnoreCase(string(payload, "trust_status"))
                    ? register(topic, payload)
                    : unregister(topic, string(payload, "participant_id"));
            case "participants:revoked", "participants:removed" -> unregister(topic, string(payload, "participant_id"));
            case "heimdall:vc_status:revoke", "heimdall:vc_status:suspend" -> unregister(topic, string(payload, "holder_did"));
            default -> new ParticipantEvent(topic, Action.IGNORE, string(payload, "participant_id"), null);
        };
    }

    private static ParticipantEvent register(String topic, JsonObject payload) {
        var did = required(topic, string(payload, "participant_id"));
        var type = string(payload, "participant_type");
        if (type != null && !AGENT.equals(type)) {
            return new ParticipantEvent(topic, Action.IGNORE, did, null);
        }
        var baseUrl = string(payload, "base_url");
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("event %s for %s has no base_url".formatted(topic, did));
        }
        return new ParticipantEvent(topic, Action.REGISTER, did, baseUrl);
    }

    private static ParticipantEvent unregister(String topic, String did) {
        return new ParticipantEvent(topic, Action.UNREGISTER, required(topic, did), null);
    }

    private static String required(String topic, String did) {
        if (did == null || did.isBlank()) {
            throw new IllegalArgumentException("event %s has no participant DID".formatted(topic));
        }
        return did;
    }

    private static String string(JsonObject object, String key) {
        return object.get(key) instanceof JsonString value ? value.getString() : null;
    }
}
