package es.upm.eunomia.catalog.common;

import java.net.URI;

/** URL rules shared by the extensions. */
public final class Urls {

    private Urls() {
    }

    /** {@code url} without its trailing slash; empty for null. */
    public static String trimSlash(String url) {
        return url == null ? "" : url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** {@code scheme://host[:port]} of an absolute URL, as written. */
    public static String origin(String url) {
        var uri = URI.create(url);
        return uri.getScheme() + "://" + uri.getRawAuthority();
    }

    /** Whether {@code url} is an absolute https URL, or an http one when {@code httpsRequired} is off. */
    public static boolean isAllowed(String url, boolean httpsRequired) {
        if (url == null) {
            return false;
        }
        try {
            var uri = URI.create(url);
            return uri.getHost() != null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || !httpsRequired && "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Whether two URLs name the same path, whatever their origin; a trailing slash does not count. */
    public static boolean samePath(String url, String other) {
        try {
            return trimSlash(URI.create(url).getPath()).equals(trimSlash(URI.create(other).getPath()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
