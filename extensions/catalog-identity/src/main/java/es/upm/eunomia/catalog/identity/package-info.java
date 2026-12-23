/**
 * Who the catalog is. {@link es.upm.eunomia.catalog.identity.CatalogIdentityExtension} loads its RSA key and certificate
 * from the vault, registers them in its Fafnir wallet and gets its credentials from the authority (Heimdall) at start.
 * It gives the other extensions the {@link es.upm.eunomia.catalog.spi.CatalogIdentity}, the
 * {@link es.upm.eunomia.catalog.spi.CredentialWallet} and the signing {@link es.upm.eunomia.catalog.gnap.GnapClient}.
 * <p>
 * {@link es.upm.eunomia.catalog.identity.PublicContextExtension} opens the web context agents reach.
 */
package es.upm.eunomia.catalog.identity;
