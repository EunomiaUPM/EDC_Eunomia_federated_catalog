package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.common.Urls;
import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.spi.iam.ClaimToken;
import org.eclipse.edc.spi.iam.IdentityService;
import org.eclipse.edc.spi.iam.TokenParameters;
import org.eclipse.edc.spi.iam.TokenRepresentation;
import org.eclipse.edc.spi.iam.VerificationContext;
import org.eclipse.edc.spi.result.Result;

/**
 * Credentials of the catalog's outgoing DSP requests, in place of DCP: the GNAP token held with the counter-party. The
 * dispatcher puts it verbatim into the {@code Authorization} header, hence the {@code Bearer} prefix agents expect.
 * <p>
 * The catalog only crawls: it serves no DSP endpoint that would need to verify incoming tokens.
 */
public class CrawlIdentityService implements IdentityService {

    /** The counter-party id: the agent's DID, which the registry uses as node id. */
    static final String AUDIENCE = "aud";

    private final CrawlTokenSource tokens;
    private final TargetNodeDirectory directory;

    public CrawlIdentityService(CrawlTokenSource tokens, TargetNodeDirectory directory) {
        this.tokens = tokens;
        this.directory = directory;
    }

    /** Only for agents in the crawler's directory: a grant that outlived the enrollment must not be used. */
    @Override
    public Result<TokenRepresentation> obtainClientCredentials(String participantContextId, TokenParameters parameters) {
        var audience = parameters.getStringClaim(AUDIENCE);
        if (audience == null) {
            return Result.failure("No audience for the GNAP token");
        }
        var node = directory.getAll(participantContextId).stream().filter(n -> audience.equals(n.id())).findFirst();
        if (node.isEmpty()) {
            return Result.failure("%s is not a crawl target".formatted(audience));
        }
        var dspUrl = node.get().targetUrl();
        return tokens.token(new CrawlTarget(participantContextId, audience, Urls.origin(dspUrl), dspUrl))
                .map(token -> TokenRepresentation.Builder.newInstance().token("Bearer " + token).build());
    }

    @Override
    public Result<ClaimToken> verifyJwtToken(String participantContextId, TokenRepresentation tokenRepresentation, VerificationContext context) {
        return Result.failure("This catalog accepts no DSP requests");
    }
}
