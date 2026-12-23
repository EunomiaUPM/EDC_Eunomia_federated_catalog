package es.upm.eunomia.catalog.spi;

/**
 * The web context agents reach, without the Management API key: GNAP grants protect what is on it. Registered by
 * {@code catalog-identity}; the extensions that serve agents add their resources to {@link #NAME}.
 */
public final class PublicContext {

    /** Name of the context, as in {@code web.http.gnap.port}. */
    public static final String NAME = "gnap";

    private PublicContext() {
    }
}
