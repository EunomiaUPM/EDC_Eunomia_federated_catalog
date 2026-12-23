/**
 * The verifier of the gate: asks an agent's wallet for its credentials and checks what it answers (OpenID for
 * Verifiable Presentations with a DCQL query, JWT credentials, Bitstring status lists).
 * <ul>
 *     <li>{@link es.upm.eunomia.catalog.gate.oid4vp.PresentationRequests} signs what the wallet is asked for.</li>
 *     <li>{@link es.upm.eunomia.catalog.gate.oid4vp.PresentationVerifier} checks who presents and that it answers this
 *     request; {@link es.upm.eunomia.catalog.gate.oid4vp.CredentialVerifier}, each credential in it.</li>
 *     <li>{@link es.upm.eunomia.catalog.gate.oid4vp.StatusListChecker} asks whether a credential was revoked, then and
 *     later; {@link es.upm.eunomia.catalog.gate.oid4vp.TrustedIssuers} says whose credentials count.</li>
 *     <li>{@link es.upm.eunomia.catalog.gate.oid4vp.DidResolver} finds the keys behind did:jwk and did:web.</li>
 * </ul>
 * It follows the rules of ymir, the library ds-protocol agents verify each other with. Nothing here knows about grants.
 */
package es.upm.eunomia.catalog.gate.oid4vp;
