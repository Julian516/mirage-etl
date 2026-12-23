package fr.mirage.server.storage;

import fr.mirage.common.io.CampaignScanParser;
import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.quality.ConsistencyChecker;
import fr.mirage.server.TestFixtures;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Registre PostgreSQL dans un vrai conteneur : migration Flyway,
 * enregistrement d'une campagne réelle, historique des traitements.
 */
@Testcontainers(disabledWithoutDocker = true)
class PostgresRegistryIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("mirage")
            .withUsername("mirage")
            .withPassword("mirage");

    private CampaignScan scanFixture() throws Exception {
        Path fixtureDir = java.nio.file.Files.createTempDirectory("mirage-fixture");
        TestFixtures.writeMinimalCampaign(fixtureDir);
        CampaignScan parsed = CampaignScanParser.parse(fixtureDir);
        return parsed.withIssues(ConsistencyChecker.check(parsed));
    }

    @Test
    void registreEtHistoriqueSurUneVraieBase() throws Exception {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();

        fr.mirage.server.storage.CampaignRegistry registry =
                new fr.mirage.server.storage.CampaignRegistry(new JdbcTemplate(dataSource),
                        com.fasterxml.jackson.databind.json.JsonMapper.builder()
                                .findAndAddModules().build());

        CampaignScan scan = scanFixture();
        registry.upsertCampaign(scan);

        List<Map<String, Object>> campaigns = registry.listCampaigns();
        assertTrue(campaigns.stream().anyMatch(m -> m.get("campaign_id").equals(TestFixtures.FIXTURE_ID)),
                "la campagne est enregistrée : " + campaigns);
        assertTrue(campaigns.stream().anyMatch(m -> "sha256".equals(m.get("algorithm"))),
                "l'algorithme est enregistré");

        long run = registry.beginRun(TestFixtures.FIXTURE_ID, "etl");
        assertTrue(run > 0);
        registry.finishRun(run, "OK", "test d'intégration");
        assertTrue(registry.listRuns(TestFixtures.FIXTURE_ID).stream()
                .anyMatch(m -> "OK".equals(m.get("status")) && "etl".equals(m.get("step"))));

        registry.recordIssues(TestFixtures.FIXTURE_ID, scan.issues());
        assertTrue(registry.listRuns(TestFixtures.FIXTURE_ID).stream()
                .anyMatch(m -> "quality".equals(m.get("step"))));
    }
}
