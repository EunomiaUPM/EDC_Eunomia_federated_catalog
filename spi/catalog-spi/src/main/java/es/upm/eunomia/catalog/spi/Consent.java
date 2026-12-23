package es.upm.eunomia.catalog.spi;

import java.time.Instant;

/**
 * An agent's consent to be in the catalog, as its enrollment grant (G1) states it. {@code origin} is where the agent
 * proved it is reachable; {@code grantId} the grant whose revocation takes the consent back; {@code expiresAt} when it
 * ends, null if it does not.
 */
public record Consent(String participantContextId, String did, String displayName, String origin, String grantId,
                      Instant expiresAt) {
}
