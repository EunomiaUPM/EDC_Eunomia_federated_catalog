package es.upm.eunomia.catalog.gate;

import java.time.Duration;
import java.util.List;

/**
 * How strict the gate is. {@code requiredTypes}: the credential types an agent presents. {@code httpsRequired}: refuse
 * plain http agents. {@code holderBinding}: the wallet must sign with the key that signed the grant request.
 * {@code enrollmentLifetime} and {@code readLifetime}: how long each kind of grant lasts at most;
 * {@code accessLifetime}: how long an access token does before it is rotated. {@code statusGrace}: how long a grant
 * lives on while the status of its credentials cannot be checked.
 */
public record GateSettings(String participantContextId, List<String> requiredTypes, boolean httpsRequired, boolean holderBinding,
                           Duration accessLifetime, Duration enrollmentLifetime, Duration readLifetime, Duration statusGrace) {
}
