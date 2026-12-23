/**
 * HTTP Message Signatures (RFC 9421) in the profile ymir uses for GNAP ({@code ymir_crypto::HttpSig}): label
 * {@code sig1}, components {@code "@method" "@target-uri"}, for a body also {@code "content-digest" "content-length"
 * "content-type"}, {@code "authorization"} when the request bears one, and parameters {@code created}, {@code keyid},
 * {@code nonce} and {@code tag="gnap"}.
 * <p>
 * {@link es.upm.eunomia.catalog.gnap.httpsig.HttpSigSigner} signs what the catalog sends,
 * {@link es.upm.eunomia.catalog.gnap.httpsig.HttpSigVerifier} checks what its gate receives. Both sides rebuild the same
 * {@link es.upm.eunomia.catalog.gnap.httpsig.SignatureBase}, so the target URI must be the exact public URL.
 */
package es.upm.eunomia.catalog.gnap.httpsig;
