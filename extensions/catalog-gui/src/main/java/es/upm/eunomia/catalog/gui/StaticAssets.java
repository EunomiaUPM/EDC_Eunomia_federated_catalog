package es.upm.eunomia.catalog.gui;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The built React console, read from the classpath under {@value #ROOT}.
 * <p>
 * Routes of the single page app ({@code /catalog/participant/...}) have no file: they get {@code index.html} and the
 * router in the browser takes over. A path that looks like a file ({@code /assets/x.js}) and does not exist is a 404,
 * not the page, so a missing asset is not served as HTML.
 */
final class StaticAssets {

    static final String ROOT = "catalog-gui/";
    static final String INDEX = "index.html";

    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("html", "text/html; charset=utf-8"),
            Map.entry("js", "text/javascript; charset=utf-8"),
            Map.entry("mjs", "text/javascript; charset=utf-8"),
            Map.entry("css", "text/css; charset=utf-8"),
            Map.entry("json", "application/json"),
            Map.entry("map", "application/json"),
            Map.entry("svg", "image/svg+xml"),
            Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"),
            Map.entry("ico", "image/x-icon"),
            Map.entry("ttf", "font/ttf"),
            Map.entry("woff", "font/woff"),
            Map.entry("woff2", "font/woff2"),
            Map.entry("txt", "text/plain; charset=utf-8"));

    /** A file of the console: its bytes, type and whether it may be cached for good (hashed names). */
    record Asset(byte[] bytes, String contentType, boolean immutable) {
    }

    private final Function<String, InputStream> resources;

    StaticAssets(Function<String, InputStream> resources) {
        this.resources = resources;
    }

    static StaticAssets fromClasspath() {
        var loader = StaticAssets.class.getClassLoader();
        return new StaticAssets(loader::getResourceAsStream);
    }

    boolean bundled() {
        return read(INDEX).isPresent();
    }

    /** The file at {@code path}, {@code index.html} for app routes, empty for missing files or bad paths. */
    Optional<Asset> resolve(String path) {
        var clean = path == null ? "" : path.replaceAll("^/+", "");
        if (clean.contains("..") || clean.contains("\\") || clean.contains("//")) {
            return Optional.empty();
        }
        if (clean.isEmpty() || clean.endsWith("/")) {
            return index();
        }
        var file = read(clean).map(bytes -> new Asset(bytes, typeOf(clean), clean.startsWith("assets/")));
        if (file.isPresent()) {
            return file;
        }
        var last = clean.substring(clean.lastIndexOf('/') + 1);
        return last.contains(".") ? Optional.empty() : index();
    }

    private Optional<Asset> index() {
        return read(INDEX).map(bytes -> new Asset(bytes, TYPES.get("html"), false));
    }

    private Optional<byte[]> read(String path) {
        try (var in = resources.apply(ROOT + path)) {
            return in == null ? Optional.empty() : Optional.of(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String typeOf(String path) {
        var dot = path.lastIndexOf('.');
        var ext = dot < 0 ? "" : path.substring(dot + 1).toLowerCase();
        return TYPES.getOrDefault(ext, "application/octet-stream");
    }
}
