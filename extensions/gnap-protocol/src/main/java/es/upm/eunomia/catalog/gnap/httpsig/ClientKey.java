package es.upm.eunomia.catalog.gnap.httpsig;

import com.nimbusds.jose.jwk.JWK;
import es.upm.eunomia.catalog.gnap.GnapIdentity;
import es.upm.eunomia.catalog.gnap.jose.Jws;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import org.eclipse.edc.spi.result.Result;

import java.io.ByteArrayInputStream;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.ParseException;
import java.time.Instant;
import java.util.Base64;

/**
 * The key a GNAP client proves possession of, from {@code client.key} of its grant request. {@code notBefore} and
 * {@code notAfter} are those of its certificate, null for a bare JWK.
 */
public record ClientKey(PublicKey publicKey, String keyId, String algorithm, Instant notBefore, Instant notAfter) {

    /** Reads {@code proof} {@code httpsig} with a {@code cert} (PEM or bare base64 DER) or a {@code jwk} with a {@code kid}. */
    public static Result<ClientKey> parse(JsonObject key) {
        if (key == null) {
            return Result.failure("client.key is required");
        }
        if (!(key.get("proof") instanceof JsonString proof) || !"httpsig".equalsIgnoreCase(proof.getString())) {
            return Result.failure("only proof httpsig is supported");
        }
        try {
            if (key.get("cert") instanceof JsonString cert) {
                return Result.success(ofCertificate(certificate(cert.getString())));
            }
            if (key.get("jwk") instanceof JsonObject jwk) {
                return ofJwk(JWK.parse(jwk.toString()));
            }
        } catch (GeneralSecurityException | ParseException | IllegalArgumentException e) {
            return Result.failure("unreadable client key: " + e.getMessage());
        }
        return Result.failure("client.key needs a cert or a jwk");
    }

    /** Whether the key may be used at {@code now}. */
    boolean validAt(Instant now) {
        return notBefore == null || !now.isBefore(notBefore) && !now.isAfter(notAfter);
    }

    private static ClientKey ofCertificate(X509Certificate certificate) {
        var publicKey = certificate.getPublicKey();
        return new ClientKey(publicKey, GnapIdentity.thumbprint(certificate), Jws.defaultAlgorithm(publicKey),
                certificate.getNotBefore().toInstant(), certificate.getNotAfter().toInstant());
    }

    private static Result<ClientKey> ofJwk(JWK jwk) throws GeneralSecurityException {
        if (jwk.getKeyID() == null) {
            return Result.failure("a JWK client key needs a kid");
        }
        var publicKey = Jws.publicKey(jwk);
        var algorithm = jwk.getAlgorithm() != null ? jwk.getAlgorithm().getName() : Jws.defaultAlgorithm(publicKey);
        return Result.success(new ClientKey(publicKey, jwk.getKeyID(), algorithm, null, null));
    }

    private static X509Certificate certificate(String value) throws CertificateException {
        var der = Base64.getMimeDecoder().decode(value.strip().replaceAll("-----[A-Z ]+-----", ""));
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
    }
}
