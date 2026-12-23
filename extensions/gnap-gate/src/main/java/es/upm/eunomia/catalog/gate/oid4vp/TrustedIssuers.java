package es.upm.eunomia.catalog.gate.oid4vp;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.common.Urls;
import okhttp3.Request;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.monitor.Monitor;

import java.io.IOException;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The DIDs whose credentials the catalog accepts: the configured ones or, when there are none, the authority's, read
 * from its DID document the first time it answers.
 */
public class TrustedIssuers implements Supplier<Set<String>> {

    private final Set<String> configured;
    private final String authorityUrl;
    private final EdcHttpClient http;
    private final Monitor monitor;
    private volatile Set<String> authority = Set.of();

    /** {@code authorityUrl}: base URL of the authority, null if there is none. */
    public TrustedIssuers(Set<String> configured, String authorityUrl, EdcHttpClient http, Monitor monitor) {
        this.configured = Set.copyOf(configured);
        this.authorityUrl = authorityUrl;
        this.http = http;
        this.monitor = monitor;
    }

    @Override
    public Set<String> get() {
        if (!configured.isEmpty()) {
            return configured;
        }
        if (authority.isEmpty() && authorityUrl != null) {
            authority = readAuthority();
        }
        return authority;
    }

    private Set<String> readAuthority() {
        var url = Urls.trimSlash(authorityUrl) + "/.well-known/did.json";
        try (var response = http.execute(new Request.Builder().url(url).get().build())) {
            if (response.isSuccessful() && response.body() != null) {
                var did = JsonText.object(response.body().string()).map(document -> document.getString("id", null));
                if (did.isPresent()) {
                    return Set.of(did.get());
                }
            }
            monitor.warning("no authority DID at %s: HTTP %d".formatted(url, response.code()));
        } catch (IOException | RuntimeException e) {
            monitor.warning("authority DID not read: " + e.getMessage());
        }
        return Set.of();
    }
}
