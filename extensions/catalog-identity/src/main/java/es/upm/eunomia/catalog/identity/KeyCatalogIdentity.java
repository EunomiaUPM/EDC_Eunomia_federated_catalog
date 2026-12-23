package es.upm.eunomia.catalog.identity;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.gnap.GnapIdentity;
import es.upm.eunomia.catalog.gnap.jose.Jws;
import es.upm.eunomia.catalog.spi.CatalogIdentity;
import jakarta.json.Json;
import jakarta.json.JsonObject;

import java.util.Base64;
import java.util.function.BooleanSupplier;

/** The {@link CatalogIdentity} of an RSA key held in this process. */
class KeyCatalogIdentity implements CatalogIdentity {

    private static final String DID_JWK = "did:jwk:";

    private final GnapIdentity key;
    private final BooleanSupplier onboarded;

    KeyCatalogIdentity(GnapIdentity key, BooleanSupplier onboarded) {
        this.key = key;
        this.onboarded = onboarded;
    }

    @Override
    public String did() {
        return key.did();
    }

    @Override
    public boolean onboarded() {
        return onboarded.getAsBoolean();
    }

    /** The JWK a did:jwk carries in itself. */
    @Override
    public JsonObject publicJwk() {
        return JsonText.object(Base64.getUrlDecoder().decode(did().substring(DID_JWK.length()))).orElseThrow();
    }

    @Override
    public String sign(String typ, JsonObject claims) {
        var header = Json.createObjectBuilder().add("alg", "RS256").add("typ", typ).add("kid", keyId()).build();
        return Jws.signRs256(key.privateKey(), header.toString(), claims.toString());
    }
}
