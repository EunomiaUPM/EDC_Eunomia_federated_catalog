package es.upm.eunomia.catalog.spi;

import jakarta.json.JsonObject;

/** The federated catalog as JSON, for the consumers of the public API (G3), the operator and the console. */
public interface FederatedCatalogView {

    /** The enrolled agents with the catalogs last crawled from them: {@code {catalog:{id,name}, participants:[...]}}. */
    JsonObject catalog();

    /** Every enrollment, whatever its state, with its crawl grant: {@code {enrollments:[...]}}. */
    JsonObject enrollments();
}
