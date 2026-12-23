package es.upm.eunomia.catalog.gnap;

import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonValue;

/**
 * A GNAP grant response as ymir serialises it (untagged): {@code error}, an approved {@code access_token} or
 * {@code credential_response}, a pending one with {@code interact}, or one still processing with only
 * {@code continue}.
 */
public record GnapResponse(Kind kind, AccessToken accessToken, String credentialUri, Continuation continuation,
                           String oid4vpUri, String asNonce, String error) {

    public enum Kind { TOKEN, CREDENTIAL, PENDING, PROCESSING, ERROR }

    /** The access token with its management URI and token; expiries in seconds from now, null when not given. */
    public record AccessToken(String value, Long expiresIn, String manageUri, String manageToken, Long manageExpiresIn) {
    }

    /** Where and with which token the grant goes on. */
    public record Continuation(String uri, String token, Long waitSeconds) {
    }

    /** Reads an answer; {@link IllegalArgumentException} or a cast error if it is not a grant response. */
    public static GnapResponse parse(JsonObject json) {
        if (json.containsKey("error")) {
            var error = json.get("error");
            return new GnapResponse(Kind.ERROR, null, null, null, null, null,
                    error.getValueType() == JsonValue.ValueType.STRING ? json.getString("error") : error.toString());
        }
        var continuation = continuation(json);
        if (json.containsKey("access_token")) {
            var token = json.getJsonObject("access_token");
            String manageUri = null;
            String manageToken = null;
            Long manageExpiresIn = null;
            if (token.containsKey("manage") && token.get("manage").getValueType() == JsonValue.ValueType.OBJECT) {
                var manage = token.getJsonObject("manage");
                manageUri = manage.getString("uri", null);
                var bound = manage.getJsonObject("access_token");
                manageToken = bound.getString("value");
                manageExpiresIn = number(bound, "expires_in");
            }
            var accessToken = new AccessToken(token.getString("value"), number(token, "expires_in"), manageUri, manageToken, manageExpiresIn);
            return new GnapResponse(Kind.TOKEN, accessToken, null, continuation, null, null, null);
        }
        if (json.containsKey("credential_response")) {
            return new GnapResponse(Kind.CREDENTIAL, null, json.getJsonObject("credential_response").getString("credential_uri"),
                    continuation, null, null, null);
        }
        if (json.containsKey("interact") && continuation != null) {
            var interact = json.getJsonObject("interact");
            return new GnapResponse(Kind.PENDING, null, null, continuation, interact.getString("oid4vp", null),
                    interact.getString("finish", null), null);
        }
        if (continuation != null) {
            return new GnapResponse(Kind.PROCESSING, null, null, continuation, null, null, null);
        }
        throw new IllegalArgumentException("Not a GNAP grant response");
    }

    private static Continuation continuation(JsonObject json) {
        if (!json.containsKey("continue") || json.get("continue").getValueType() != JsonValue.ValueType.OBJECT) {
            return null;
        }
        var cont = json.getJsonObject("continue");
        return new Continuation(cont.getString("uri"), cont.getJsonObject("access_token").getString("value"), number(cont, "wait"));
    }

    private static Long number(JsonObject json, String key) {
        return json.get(key) instanceof JsonNumber n ? n.longValue() : null;
    }
}
