package es.upm.eunomia.catalog.gnap;

import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.spi.iam.ClaimToken;
import org.eclipse.edc.spi.iam.IdentityService;
import org.eclipse.edc.spi.iam.TokenParameters;
import org.eclipse.edc.spi.iam.TokenRepresentation;
import org.eclipse.edc.spi.iam.VerificationContext;
import org.eclipse.edc.spi.result.Result;

import java.net.URI;

/**
 * Credentials of the catalog's outgoing DSP requests: the GNAP access token held with the counter-party, which the
 * dispatcher puts verbatim into the {@code Authorization} header, hence the {@code Bearer} prefix ds-protocol expects.
 * The audience is the counter-party id, the agent DID the webhook used as node id; the directory gives its DSP URL so
 * a missing grant can be started from here too.
 * <p>
 * The catalog only crawls: it serves no DSP endpoint that would need to verify incoming tokens.
 */
public class GnapIdentityService implements IdentityService {

    static final String AUDIENCE = "aud";

    private final GnapGrantService grants;
    private final TargetNodeDirectory directory;

    public GnapIdentityService(GnapGrantService grants, TargetNodeDirectory directory) {
        this.grants = grants;
        this.directory = directory;
    }

    @Override
    public Result<TokenRepresentation> obtainClientCredentials(String participantContextId, TokenParameters parameters) {
        var audience = parameters.getStringClaim(AUDIENCE);
        if (audience == null) {
            return Result.failure("No audience for the GNAP token");
        }
        var node = directory.getAll(participantContextId).stream().filter(n -> audience.equals(n.id())).findFirst();
        var dspBase = node.map(n -> GnapClient.trim(n.targetUrl())).orElse(null);
        var baseUrl = dspBase == null ? null : origin(dspBase);
        return grants.token(participantContextId, audience, baseUrl, dspBase)
                .map(token -> TokenRepresentation.Builder.newInstance().token("Bearer " + token).build());
    }

    @Override
    public Result<ClaimToken> verifyJwtToken(String participantContextId, TokenRepresentation tokenRepresentation, VerificationContext context) {
        return Result.failure("This catalog accepts no DSP requests");
    }

    static String origin(String url) {
        var uri = URI.create(url);
        return uri.getScheme() + "://" + uri.getRawAuthority();
    }
}
