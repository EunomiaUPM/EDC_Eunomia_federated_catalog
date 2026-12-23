package es.upm.eunomia.catalog.spi;

import jakarta.json.JsonObject;

/** The grants the gate received (G1 enrollment, G3 read) as JSON, for the console. */
public interface GateGrantsView {

    /** The latest grants, newest first: {@code {grants:[...], limit}}. Tokens, hashes and keys stay out. */
    JsonObject latest();
}
