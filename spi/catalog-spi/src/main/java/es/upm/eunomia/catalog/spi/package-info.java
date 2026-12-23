/**
 * The contracts between the extensions of the federated catalog. Each extension implements some and injects others, so
 * none of them depends on another one's classes:
 * <ul>
 *     <li>{@link es.upm.eunomia.catalog.spi.CatalogIdentity} and {@link es.upm.eunomia.catalog.spi.CredentialWallet}:
 *     who the catalog is, from {@code catalog-identity}.</li>
 *     <li>{@link es.upm.eunomia.catalog.spi.CrawlAccess}: the grants the catalog crawls with, from {@code crawl-access}.</li>
 *     <li>{@link es.upm.eunomia.catalog.spi.EnrollmentLifecycle} and
 *     {@link es.upm.eunomia.catalog.spi.FederatedCatalogView}: who is in the catalog, from {@code participant-registry}.</li>
 *     <li>{@link es.upm.eunomia.catalog.spi.GateGrantsView}: the grants the catalog gave, from {@code gnap-gate}.</li>
 * </ul>
 */
package es.upm.eunomia.catalog.spi;
