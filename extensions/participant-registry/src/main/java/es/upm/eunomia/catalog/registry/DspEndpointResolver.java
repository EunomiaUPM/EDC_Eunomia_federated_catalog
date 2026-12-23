package es.upm.eunomia.catalog.registry;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.result.Result;

import java.io.IOException;
import java.io.StringReader;

/**
 * Finds the DSP endpoint of an agent from its {@code /.well-known/dspace-version} document (DSP 2025-1, section 4.3),
 * the same way Heimdall does: the entry of the wanted version, its {@code path} appended to the base URL unless it
 * is already absolute.
 * <p>
 * Agents do not share one layout (an EDC connector answers on {@code /api/dsp/2025-1}, a ds-protocol agent on
 * {@code /dsp/current}). The endpoint must stay on the origin the agent proved it controls when it enrolled: an
 * absolute path to another origin, or a redirect to one, is refused, so enrolling cannot point the crawler elsewhere.
 */
public class DspEndpointResolver {

    static final String WELL_KNOWN = "/.well-known/dspace-version";

    private final EdcHttpClient httpClient;
    private final String version;

    public DspEndpointResolver(EdcHttpClient httpClient, String version) {
        this.httpClient = httpClient;
        this.version = version;
    }

    /**
     * The DSP endpoint for {@code version} announced by the agent at {@code baseUrl}.
     */
    public Result<String> resolve(String baseUrl) {
        var base = trimSlashes(baseUrl);
        Request request;
        try {
            request = new Request.Builder().url(base + WELL_KNOWN).get().build();
        } catch (IllegalArgumentException e) {
            return Result.failure("invalid base URL %s".formatted(baseUrl));
        }
        return httpClient.execute(request, response -> read(base, response));
    }

    private Result<String> read(String base, Response response) {
        var served = response.request().url();
        if (!origin(served.toString()).equals(origin(base))) {
            return Result.failure("%s redirected to another origin, %s".formatted(base + WELL_KNOWN, origin(served.toString())));
        }
        if (!response.isSuccessful()) {
            return Result.failure("%s answered %d".formatted(response.request().url(), response.code()));
        }
        JsonObject document;
        try (var reader = Json.createReader(new StringReader(response.body().string()))) {
            document = reader.readObject();
        } catch (IOException | RuntimeException e) {
            return Result.failure("unreadable %s: %s".formatted(WELL_KNOWN, e.getMessage()));
        }
        var versions = document.get("protocolVersions");
        if (versions == null || versions.getValueType() != JsonValue.ValueType.ARRAY) {
            return Result.failure("%s has no protocolVersions".formatted(WELL_KNOWN));
        }
        return versions.asJsonArray().stream()
                .filter(entry -> entry.getValueType() == JsonValue.ValueType.OBJECT)
                .map(JsonValue::asJsonObject)
                .filter(entry -> version.equals(text(entry, "version")))
                .map(entry -> text(entry, "path"))
                .filter(path -> path != null && !path.isBlank())
                .findFirst()
                .map(path -> endpoint(base, path))
                .orElseGet(() -> Result.failure("the agent does not announce DSP %s".formatted(version)));
    }

    private static Result<String> endpoint(String base, String path) {
        var trimmed = trimSlashes(path);
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return origin(trimmed).equals(origin(base)) ? Result.success(trimmed)
                    : Result.failure("the DSP endpoint %s is not on the agent's origin %s".formatted(trimmed, origin(base)));
        }
        return Result.success(base + (trimmed.startsWith("/") ? trimmed : "/" + trimmed));
    }

    /** Scheme, host and port, lower case, the default port made explicit. */
    static String origin(String url) {
        var parsed = HttpUrl.parse(url);
        if (parsed == null) {
            return "invalid:" + url;
        }
        return parsed.scheme() + "://" + parsed.host() + ":" + parsed.port();
    }

    private static String text(JsonObject object, String key) {
        return object.get(key) instanceof JsonString value ? value.getString() : null;
    }

    private static String trimSlashes(String url) {
        var end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') {
            end--;
        }
        return url.substring(0, end).trim();
    }
}
