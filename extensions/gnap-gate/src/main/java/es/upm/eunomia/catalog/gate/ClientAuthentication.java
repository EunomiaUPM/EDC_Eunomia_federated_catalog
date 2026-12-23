package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.gnap.Secrets;
import es.upm.eunomia.catalog.gnap.httpsig.ClientKey;
import es.upm.eunomia.catalog.gnap.httpsig.HttpSigVerifier;
import es.upm.eunomia.catalog.gnap.httpsig.SignedRequest;
import jakarta.json.JsonObject;

/** Who is calling: the agent proves it with a signature by its key and, once it has a grant, with that grant's token. */
class ClientAuthentication {

    private static final String SCHEME = "GNAP ";

    private final HttpSigVerifier signatures;

    ClientAuthentication(HttpSigVerifier signatures) {
        this.signatures = signatures;
    }

    /** The client of a new grant request, once {@code request} proves to be signed for {@code url} with its key. */
    GateGrant.Client newClient(JsonObject body, SignedRequest request, String url) {
        var client = JsonText.object(body, "client").orElseThrow(() -> GateException.invalidClient("client is required"));
        var keyJson = JsonText.object(client, "key").orElse(null);
        var key = ClientKey.parse(keyJson);
        if (key.failed()) {
            throw GateException.invalidClient(key.getFailureDetail());
        }
        var name = JsonText.object(client, "display").map(d -> d.getString("name", "").strip()).orElse("");
        if (name.isEmpty()) {
            throw GateException.invalidClient("client.display.name is required");
        }
        requireSignature(request, url, key.getContent());
        return new GateGrant.Client(keyJson.toString(), name, client.getString("class_id", null));
    }

    /** Requires the token hashed as {@code tokenHash} and a signature by the grant's own key for {@code url}. */
    void require(GateGrant grant, String tokenHash, SignedRequest request, String url) {
        var authorization = request.header("authorization");
        if (authorization == null || !authorization.startsWith(SCHEME)
                || !Secrets.same(Secrets.hash(authorization.substring(SCHEME.length()).strip()), tokenHash)) {
            throw new GateException(401, "invalid_request", "missing or wrong GNAP token");
        }
        var key = grant.client().key();
        if (key.failed()) {
            throw GateException.denied(500, "the stored client key is unreadable");
        }
        requireSignature(request, url, key.getContent());
    }

    private void requireSignature(SignedRequest request, String url, ClientKey key) {
        var verified = signatures.verify(request.at(url), key);
        if (verified.failed()) {
            throw GateException.notProven(verified.getFailureDetail());
        }
    }
}
