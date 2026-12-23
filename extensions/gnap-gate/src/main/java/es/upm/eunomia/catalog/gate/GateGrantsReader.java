package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.spi.GateGrantsView;
import jakarta.json.Json;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;

import java.util.Locale;
import java.util.Set;

/** The grants the gate received, for the console: who asked, for what, and how it stands. */
class GateGrantsReader implements GateGrantsView {

    /** Most grants shown at once. */
    static final int LIMIT = 200;

    private final GateGrantStore grants;
    private final String participantContextId;

    GateGrantsReader(GateGrantStore grants, String participantContextId) {
        this.grants = grants;
        this.participantContextId = participantContextId;
    }

    @Override
    public JsonObject latest() {
        var items = Json.createArrayBuilder();
        grants.latest(participantContextId, LIMIT).forEach(grant -> items.add(item(grant)));
        return Json.createObjectBuilder().add("grants", items).add("limit", LIMIT).build();
    }

    private static JsonObjectBuilder item(GateGrant grant) {
        var item = Json.createObjectBuilder()
                .add("id", grant.id())
                .add("state", grant.state().name().toLowerCase(Locale.ROOT))
                .add("access", purposes(grant.purposes()))
                .add("requested", purposes(grant.requested()));
        JsonText.addIfPresent(item, "holder_did", grant.holder().did());
        JsonText.addIfPresent(item, "name", grant.client().displayName());
        JsonText.addIfPresent(item, "reason", grant.reason());
        JsonText.addIfPresent(item, "created_at", grant.createdAt());
        JsonText.addIfPresent(item, "updated_at", grant.updatedAt());
        JsonText.addIfPresent(item, "access_expires_at", grant.tokens().accessExpiresAt());
        JsonText.addIfPresent(item, "expires_at", grant.tokens().manageExpiresAt());
        JsonText.addIfPresent(item, "credential_expires_at", grant.holder().credentialExpiresAt());
        return item;
    }

    private static JsonArrayBuilder purposes(Set<Purpose> purposes) {
        var array = Json.createArrayBuilder();
        purposes.stream().sorted().forEach(purpose -> array.add(purpose.name().toLowerCase(Locale.ROOT)));
        return array;
    }
}
