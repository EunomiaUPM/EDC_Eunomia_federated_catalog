/**
 * Who is in the catalog. An agent is in it because it consented, through an enrollment grant (G1) of the catalog's gate,
 * and leaves when it takes that back; the catalog never adds one on its own.
 * <p>
 * {@link es.upm.eunomia.catalog.registry.EnrollmentService} keeps the {@link es.upm.eunomia.catalog.registry.Enrollment}s
 * and answers the gate as {@link es.upm.eunomia.catalog.spi.EnrollmentLifecycle}.
 * {@link es.upm.eunomia.catalog.registry.CrawlTargets} turns the active ones into what EDC's crawler visits, and
 * {@link es.upm.eunomia.catalog.registry.EnrollmentReconciler} repairs any difference between the two, so a lost write
 * or a restart only delays things. {@link es.upm.eunomia.catalog.registry.FederatedCatalogReader} is the result: the
 * catalogs cached from the agents enrolled now.
 */
package es.upm.eunomia.catalog.registry;
