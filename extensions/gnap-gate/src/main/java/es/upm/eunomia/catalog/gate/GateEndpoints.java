package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.Urls;

/**
 * The public URLs of the gate, on the paths a ds-protocol agent uses for its own. {@code publicUrl} is the base the
 * agents reach the catalog at: they sign these URLs, so the gate checks against them and not against the ones a proxy
 * leaves in the request.
 */
public record GateEndpoints(String publicUrl) {

    public static final String API = "/api/v1";
    public static final String GATE = API + "/gate";
    public static final String VERIFIER = API + "/verifier";
    public static final String FEDERATED_CATALOG = API + "/federated-catalog";
    private static final String PARTICIPANTS = API + "/participants";

    public GateEndpoints {
        publicUrl = Urls.trimSlash(publicUrl);
    }

    /** The authorization server, as the DID document announces it. */
    public String gate() {
        return publicUrl + GATE;
    }

    /** Where grants are asked for. */
    public String grant() {
        return gate() + "/access";
    }

    public String continuation(String continueId) {
        return gate() + "/continue/" + continueId;
    }

    public String management(String manageId) {
        return gate() + "/token/" + manageId;
    }

    /** Where the wallet gets the presentation request of an interaction. */
    public String presentationRequest(String verificationState) {
        return publicUrl + VERIFIER + "/request/" + verificationState;
    }

    /** Where the wallet sends the presentation. */
    public String presentation(String verificationState) {
        return publicUrl + VERIFIER + "/verify/" + verificationState;
    }

    /** What a read grant opens. */
    public String federatedCatalog() {
        return publicUrl + FEDERATED_CATALOG;
    }

    /** The same, as ds-protocol agents name what they read from each other. */
    public String federatedDatasets() {
        return federatedCatalog() + "/catalog/datasets";
    }

    /** What an enrollment grant enters. */
    public String registry() {
        return publicUrl + PARTICIPANTS;
    }
}
