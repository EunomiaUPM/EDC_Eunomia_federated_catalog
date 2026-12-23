/**
 * GNAP (RFC 9635) as ds-protocol agents and Heimdall speak it, without any EDC extension: what a client sends
 * ({@link es.upm.eunomia.catalog.gnap.GnapClient}) and reads ({@link es.upm.eunomia.catalog.gnap.GnapResponse}), and the
 * pieces client and server must compute alike ({@link es.upm.eunomia.catalog.gnap.InteractionHash},
 * {@link es.upm.eunomia.catalog.gnap.AccessRight}).
 * <p>
 * {@code httpsig} holds the message signatures (RFC 9421) that bind each request to its key, {@code jose} the JWS
 * primitives those and the OID4VP credentials share. The catalog's client side is in {@code crawl-access}, its server
 * side in {@code gnap-gate}.
 */
package es.upm.eunomia.catalog.gnap;
