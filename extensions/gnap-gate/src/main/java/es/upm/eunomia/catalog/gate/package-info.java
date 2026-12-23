/**
 * The catalog's GNAP authorization server (RFC 9635), wire-compatible with the gate of a ds-protocol agent.
 * <p>
 * An agent asks for one or both of two accesses ({@link es.upm.eunomia.catalog.gate.Purpose}): to be listed in the
 * catalog (G1) and to read it (G3). The path of a grant, one class per step:
 * <ol>
 *     <li>{@link es.upm.eunomia.catalog.gate.GrantRequestService}: a request signed with the agent's key opens the
 *     grant and answers with a link for its wallet.</li>
 *     <li>{@link es.upm.eunomia.catalog.gate.PresentationService}: the wallet presents its credentials (OID4VP) and the
 *     agent is told the outcome.</li>
 *     <li>{@link es.upm.eunomia.catalog.gate.ContinuationService}: the agent continues, signed, and gets its tokens;
 *     later it may ask for more on the same grant.</li>
 *     <li>{@link es.upm.eunomia.catalog.gate.TokenManagementService}: it rotates its tokens or revokes the grant.</li>
 *     <li>{@link es.upm.eunomia.catalog.gate.ReadAccess} checks a token on every read, and
 *     {@link es.upm.eunomia.catalog.gate.GrantRevalidation} ends the grants whose credentials no longer stand.</li>
 * </ol>
 * {@link es.upm.eunomia.catalog.gate.GateServices} puts them together and
 * {@link es.upm.eunomia.catalog.gate.GnapGateExtension} plugs them into the runtime. Who is in the catalog is decided
 * by the participant registry, reached through {@link es.upm.eunomia.catalog.spi.EnrollmentLifecycle}.
 */
package es.upm.eunomia.catalog.gate;
