package es.upm.eunomia.catalog.webhook;

import org.eclipse.edc.catalog.directory.sql.SqlTargetNodeDirectory;
import org.eclipse.edc.catalog.directory.sql.schema.postgres.PostgresDialectStatements;
import org.eclipse.edc.crawler.spi.TargetNodeDirectory;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.sql.DriverManagerConnectionFactory;
import org.eclipse.edc.sql.SqlQueryExecutor;
import org.eclipse.edc.sql.datasource.ConnectionFactoryDataSource;
import org.eclipse.edc.transaction.datasource.spi.DefaultDataSourceRegistry;
import org.eclipse.edc.transaction.spi.NoopTransactionContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static es.upm.eunomia.catalog.webhook.HeimdallEvents.BASE_URL;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.DID;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.DSP_URL;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.participant;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.registered;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.sign;
import static es.upm.eunomia.catalog.webhook.HeimdallEvents.SECRET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The controller against the directory of {@code federatedcatalog-feature-sql-bom}, on a schema created by the
 * migration image of the deployment ({@code ghcr.io/eclipse-edc/controlplane-migrations}), not by the runtime.
 */
@Tag("integration")
class ParticipantWebhookPostgresIntegrationTest {

    private static final String CONTEXT_ID = "did:web:federated-catalog.org";
    private static final String MIGRATIONS_IMAGE = "ghcr.io/eclipse-edc/controlplane-migrations:1.0.0";
    private static final Network NETWORK = Network.newNetwork();
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
            .withNetwork(NETWORK)
            .withNetworkAliases("postgres");

    private final DspEndpointResolver resolver = mock();
    private ParticipantWebhookController controller;
    private TargetNodeDirectory directory;

    @BeforeAll
    static void migrate() {
        POSTGRES.start();
        try (var migrations = new GenericContainer<>(MIGRATIONS_IMAGE)
                .withNetwork(NETWORK)
                .withEnv(Map.of(
                        "FLYWAY_URL", "jdbc:postgresql://postgres:5432/" + POSTGRES.getDatabaseName(),
                        "FLYWAY_USER", POSTGRES.getUsername(),
                        "FLYWAY_PASSWORD", POSTGRES.getPassword()))
                .withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(2)))) {
            migrations.start();
        }
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
        NETWORK.close();
    }

    @BeforeEach
    void setUp() throws SQLException {
        query("DELETE FROM edc_target_node_directory");
        var properties = new Properties();
        properties.put("user", POSTGRES.getUsername());
        properties.put("password", POSTGRES.getPassword());
        var registry = new DefaultDataSourceRegistry();
        registry.register("default", new ConnectionFactoryDataSource(new DriverManagerConnectionFactory(), POSTGRES.getJdbcUrl(), properties));
        directory = new SqlTargetNodeDirectory(registry, "default", new NoopTransactionContext(), () -> JsonMapper.builder().build(),
                new SqlQueryExecutor(), new PostgresDialectStatements());
        controller = new ParticipantWebhookController(directory, new HmacSignatureVerifier(() -> SECRET), resolver,
                mock(Monitor.class), CONTEXT_ID, "dataspace-protocol-http:2025-1", true);
        when(resolver.resolve(BASE_URL)).thenReturn(Result.success(DSP_URL));
    }

    @Test
    void registrationWritesTheRowWithTheSixFields() throws SQLException {
        var body = registered(DID, BASE_URL);

        assertThat(controller.receive(sign(body), null, "1", body).getStatus()).isEqualTo(204);

        assertThat(query("SELECT name, id, counter_party_id, target_url, participant_context_id, supported_protocols::text FROM edc_target_node_directory"))
                .containsExactly(List.of(DID, DID, DID, DSP_URL, CONTEXT_ID, "[\"dataspace-protocol-http:2025-1\"]"));
        assertThat(directory.getAll(CONTEXT_ID)).singleElement()
                .satisfies(node -> assertThat(node.supportedProtocols()).containsExactly("dataspace-protocol-http:2025-1"));
    }

    @Test
    void repeatedRegistrationKeepsOneRowAndUpdatesIt() throws SQLException {
        var body = registered(DID, BASE_URL);
        controller.receive(sign(body), null, "1", body);
        controller.receive(sign(body), null, "1", body);

        when(resolver.resolve("https://nuevo.proveedor-a.org"))
                .thenReturn(Result.success("https://nuevo.proveedor-a.org/api/dsp/2025-1"));
        var moved = participant("updated", DID, "https://nuevo.proveedor-a.org", "Agent");
        assertThat(controller.receive(sign(moved), null, "2", moved).getStatus()).isEqualTo(204);

        assertThat(query("SELECT target_url FROM edc_target_node_directory WHERE id = '" + DID + "'"))
                .containsExactly(List.of("https://nuevo.proveedor-a.org/api/dsp/2025-1"));
    }

    @Test
    void revocationDeletesTheRowAndARepeatedOneIsHarmless() throws SQLException {
        var body = registered(DID, BASE_URL);
        controller.receive(sign(body), null, "1", body);
        var revoked = participant("revoked", DID, BASE_URL, "Agent");

        assertThat(controller.receive(sign(revoked), null, "2", revoked).getStatus()).isEqualTo(204);
        assertThat(controller.receive(sign(revoked), null, "2", revoked).getStatus()).isEqualTo(204);

        assertThat(query("SELECT id FROM edc_target_node_directory")).isEmpty();
    }

    private static List<List<String>> query(String sql) throws SQLException {
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            if (!sql.startsWith("SELECT")) {
                statement.execute(sql);
                return List.of();
            }
            var rows = new ArrayList<List<String>>();
            try (var resultSet = statement.executeQuery(sql)) {
                var columns = resultSet.getMetaData().getColumnCount();
                while (resultSet.next()) {
                    var row = new ArrayList<String>();
                    for (var i = 1; i <= columns; i++) {
                        row.add(resultSet.getString(i));
                    }
                    rows.add(row);
                }
            }
            return rows;
        }
    }
}
