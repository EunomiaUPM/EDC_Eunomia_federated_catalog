package es.upm.eunomia.catalog.gate.oid4vp;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.common.Urls;
import es.upm.eunomia.catalog.gnap.jose.Jws;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import okhttp3.Request;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.result.Result;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.text.ParseException;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The public key behind a DID URL, as ymir resolves it: {@code did:jwk} from the key it carries (method {@code #0}),
 * {@code did:web} from its {@code did.json}, over http only for local domains, and only if the document's id is the DID.
 */
public class DidResolver {

    /** How a did:web starts. */
    public static final String WEB = "did:web:";
    private static final String JWK = "did:jwk:";
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "host.docker.internal");

    private final EdcHttpClient http;

    public DidResolver(EdcHttpClient http) {
        this.http = http;
    }

    /** The key of the verification method {@code kid} ({@code <did>#<fragment>}) usable for authentication or assertion. */
    public Result<PublicKey> key(String kid) {
        if (kid == null || !kid.startsWith("did:") || !kid.contains("#")) {
            return Result.failure("kid is not a DID URL");
        }
        var did = did(kid);
        try {
            if (did.startsWith(JWK)) {
                return ofDidJwk(did, kid);
            }
            if (did.startsWith(WEB)) {
                return fetch(webUrl(did)).compose(document -> ofDocument(document, did, kid));
            }
        } catch (IllegalArgumentException e) {
            return Result.failure("unusable key in %s: %s".formatted(did, e.getMessage()));
        }
        return Result.failure("unsupported DID method in " + did);
    }

    /** The DID of a DID URL. */
    public static String did(String didUrl) {
        var hash = didUrl.indexOf('#');
        return hash < 0 ? didUrl : didUrl.substring(0, hash);
    }

    /** The origin a did:web is bound to ({@code scheme://host[:port]}), where its agent serves its well-known files. */
    public static String webOrigin(String did) {
        return Urls.origin(webUrl(did));
    }

    /** The did.json URL of a did:web: path segments after the domain, {@code %3A} for a port. */
    static String webUrl(String did) {
        var segments = List.of(did.substring(WEB.length()).split(":"));
        var host = URLDecoder.decode(segments.get(0), StandardCharsets.UTF_8);
        var hostname = host.contains(":") ? host.substring(0, host.indexOf(':')) : host;
        var scheme = local(hostname) ? "http" : "https";
        if (segments.size() == 1) {
            return scheme + "://" + host + "/.well-known/did.json";
        }
        return scheme + "://" + host + "/" + String.join("/", segments.subList(1, segments.size())) + "/did.json";
    }

    private static boolean local(String hostname) {
        var name = hostname.toLowerCase(Locale.ROOT);
        return LOCAL_HOSTS.contains(name) || name.endsWith(".localhost");
    }

    private static Result<PublicKey> ofDidJwk(String did, String kid) {
        if (!kid.equals(did + "#0")) {
            return Result.failure("a did:jwk has only the method #0");
        }
        return publicKey(did, new String(Base64.getUrlDecoder().decode(did.substring(JWK.length())), StandardCharsets.UTF_8));
    }

    /** The method may be named in full or by its fragment alone. */
    private static Result<PublicKey> ofDocument(JsonObject document, String did, String kid) {
        if (!did.equals(document.getString("id", null))) {
            return Result.failure("the document of %s has another id".formatted(did));
        }
        if (!(document.get("verificationMethod") instanceof JsonArray methods)) {
            return Result.failure("%s has no verification methods".formatted(did));
        }
        var names = Set.of(kid, kid.substring(kid.indexOf('#')));
        return methods.stream()
                .filter(JsonObject.class::isInstance).map(JsonObject.class::cast)
                .filter(method -> names.contains(method.getString("id", "")) && method.get("publicKeyJwk") instanceof JsonObject)
                .findFirst()
                .map(method -> publicKey(did, method.getJsonObject("publicKeyJwk").toString()))
                .orElseGet(() -> Result.failure("%s has no method %s with a publicKeyJwk".formatted(did, kid)));
    }

    private static Result<PublicKey> publicKey(String did, String jwk) {
        try {
            return Result.success(Jws.publicKey(com.nimbusds.jose.jwk.JWK.parse(jwk)));
        } catch (GeneralSecurityException | ParseException | IllegalArgumentException e) {
            return Result.failure("unusable key in %s: %s".formatted(did, e.getMessage()));
        }
    }

    private Result<JsonObject> fetch(String url) {
        try (var response = http.execute(new Request.Builder().url(url).get().build())) {
            if (!response.isSuccessful() || response.body() == null) {
                return Result.failure("%s answered %d".formatted(url, response.code()));
            }
            return JsonText.object(response.body().string()).map(Result::success)
                    .orElseGet(() -> Result.failure("%s is not a DID document".formatted(url)));
        } catch (IOException | RuntimeException e) {
            return Result.failure("%s not resolved: %s".formatted(url, e.getMessage()));
        }
    }
}
