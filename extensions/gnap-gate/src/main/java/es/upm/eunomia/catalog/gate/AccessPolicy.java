package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.common.JsonText;
import es.upm.eunomia.catalog.common.Urls;
import es.upm.eunomia.catalog.gnap.AccessRight;
import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import jakarta.json.JsonValue;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Between the {@code access} of GNAP messages and what the gate grants. Everything an agent asks for has to be
 * something the gate knows: one unknown access refuses the whole request.
 */
class AccessPolicy {

    private final GateEndpoints endpoints;

    AccessPolicy(GateEndpoints endpoints) {
        this.endpoints = endpoints;
    }

    /** What the {@code access} array asks for. */
    Set<Purpose> asked(JsonValue access) {
        var purposes = EnumSet.noneOf(Purpose.class);
        if (access instanceof JsonArray items) {
            for (var item : items) {
                purposes.add(purpose(item).orElseThrow(this::unknownAccess));
            }
        }
        if (purposes.isEmpty()) {
            throw unknownAccess();
        }
        return purposes;
    }

    /** {@code purposes} as the {@code access} of an issued token. */
    JsonArray granted(Set<Purpose> purposes) {
        var access = Json.createArrayBuilder();
        if (purposes.contains(Purpose.ENROLL)) {
            access.add(AccessRight.of(AccessRight.ENROLLMENT, endpoints.registry()));
        }
        if (purposes.contains(Purpose.READ)) {
            access.add(AccessRight.of(AccessRight.CATALOG, endpoints.federatedCatalog()));
        }
        return access.build();
    }

    private Optional<Purpose> purpose(JsonValue value) {
        if (!(value instanceof JsonObject item) || item.containsKey("identifier")
                || item.containsKey("actions") && !(item.get("actions") instanceof JsonArray)) {
            return Optional.empty();
        }
        var locations = item.get("locations") instanceof JsonArray array ? JsonText.strings(array) : List.<String>of();
        return switch (item.getString("type", "")) {
            case AccessRight.ENROLLMENT -> locations.stream().allMatch(l -> Urls.samePath(l, endpoints.registry()))
                    ? Optional.of(Purpose.ENROLL) : Optional.empty();
            case AccessRight.CATALOG -> readAt(locations, endpoints.federatedCatalog());
            case AccessRight.DATASET -> readAt(locations, endpoints.federatedDatasets());
            default -> Optional.empty();
        };
    }

    private static Optional<Purpose> readAt(List<String> locations, String expected) {
        return locations.size() == 1 && Urls.samePath(locations.get(0), expected) ? Optional.of(Purpose.READ) : Optional.empty();
    }

    private GateException unknownAccess() {
        return GateException.invalidRequest("ask only for %s at %s and/or catalog at %s"
                .formatted(AccessRight.ENROLLMENT, endpoints.registry(), endpoints.federatedCatalog()));
    }
}
