package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.gate.store.InMemoryGateGrantStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class GateGrantsReaderTest {

    private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");

    private final InMemoryGateGrantStore store = new InMemoryGateGrantStore();

    private void grant(String id, String context, Set<Purpose> purposes, GateGrant.State state, Instant createdAt) {
        store.save(null, new GateGrant(id, context, purposes, Set.of(), state,
                new GateGrant.Client("client-key", "Agent " + id, null),
                new GateGrant.Interaction("https://catalog/gate", "https://agent/finish", "client-nonce", "sha-256", "as-nonce",
                        "state-" + id, "vp-nonce", null, createdAt),
                new GateGrant.Continuation("continue-" + id, "continue-hash"),
                new GateGrant.Holder("did:web:" + id, null, null, null),
                new GateGrant.Tokens("access-hash-" + id, null, "manage-" + id, "manage-hash", createdAt.plusSeconds(3600)),
                null, createdAt, createdAt, 0));
    }

    @Test
    void listsTheGrantsOfItsContextNewestFirst() {
        grant("a", "ctx", Set.of(Purpose.ENROLL), GateGrant.State.APPROVED, NOW);
        grant("b", "ctx", Set.of(Purpose.ENROLL, Purpose.READ), GateGrant.State.REVOKED, NOW.plusSeconds(60));
        grant("c", "other", Set.of(Purpose.READ), GateGrant.State.APPROVED, NOW.plusSeconds(120));

        var grants = new GateGrantsReader(store, "ctx").latest().getJsonArray("grants");

        assertThat(grants).hasSize(2);
        var newest = grants.getJsonObject(0);
        assertThat(newest.getString("id")).isEqualTo("b");
        assertThat(newest.getString("state")).isEqualTo("revoked");
        assertThat(newest.getJsonArray("access").getValuesAs(jakarta.json.JsonString::getString)).containsExactly("enroll", "read");
        assertThat(newest.getString("holder_did")).isEqualTo("did:web:b");
        assertThat(newest.getString("name")).isEqualTo("Agent b");
        assertThat(grants.getJsonObject(1).getString("id")).isEqualTo("a");
    }

    @Test
    void leavesTokensAndKeysOut() {
        grant("a", "ctx", Set.of(Purpose.READ), GateGrant.State.APPROVED, NOW);

        var json = new GateGrantsReader(store, "ctx").latest().toString();

        assertThat(json).doesNotContain("hash", "nonce", "client-key", "continue-", "manage-a");
    }
}
