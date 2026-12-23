package es.upm.eunomia.catalog.gnap;

import jakarta.json.Json;
import jakarta.json.JsonObject;

/** The access rights of the GNAP4DS profile: the {@code type} URIs and the shape they are asked for and granted in. */
public final class AccessRight {

    /** To be listed in the catalog (G1), at its registry. */
    public static final String ENROLLMENT = "https://w3id.org/gnap4ds/enrollment";
    /** To read the federated catalog (G3). */
    public static final String CATALOG = "https://w3id.org/gnap4ds/catalog";
    /** To read datasets under a catalog endpoint, as ds-protocol agents ask each other. */
    public static final String DATASET = "https://w3id.org/gnap4ds/dataset";

    private AccessRight() {
    }

    /** {@code {"type": type, "locations": [location]}}. */
    public static JsonObject of(String type, String location) {
        return Json.createObjectBuilder()
                .add("type", type)
                .add("locations", Json.createArrayBuilder().add(location))
                .build();
    }
}
