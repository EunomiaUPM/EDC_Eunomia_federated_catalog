package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.common.Urls;
import es.upm.eunomia.catalog.gnap.InteractionHash;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;

import java.util.List;

/** The {@code interact} of a request: how the agent wants to be told that its wallet finished. */
record InteractionRequest(String finishUri, String clientNonce, String hashMethod) {

    /** Reads the only interaction served: an OID4VP presentation that ends with a push. */
    static InteractionRequest parse(JsonObject body, boolean httpsRequired) {
        var interact = JsonText.object(body, "interact").orElse(null);
        var start = interact != null && interact.get("start") instanceof JsonArray modes ? JsonText.strings(modes) : List.<String>of();
        var finish = JsonText.object(interact, "finish").orElse(null);
        if (!start.contains("oid4vp") && !start.contains("oidc4vp") || finish == null) {
            throw refused("interact.start must offer oid4vp, with a finish");
        }
        if (!"push".equals(finish.getString("method", null))) {
            throw refused("only finish method push is supported");
        }
        var uri = finish.getString("uri", null);
        var nonce = finish.getString("nonce", null);
        var hashMethod = finish.getString("hash_method", InteractionHash.DEFAULT_METHOD);
        if (uri == null || nonce == null || nonce.isBlank() || !InteractionHash.supports(hashMethod)) {
            throw refused("finish needs a uri, a nonce and a sha-256/384/512 hash_method");
        }
        if (!Urls.isAllowed(uri, httpsRequired)) {
            throw refused("finish.uri must be an absolute https URL");
        }
        return new InteractionRequest(uri, nonce, hashMethod);
    }

    private static GateException refused(String reason) {
        return new GateException(400, "invalid_interaction", reason);
    }
}
