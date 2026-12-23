package fr.mirage.server.etl;

import fr.mirage.common.io.JsonSupport;
import fr.mirage.server.TestFixtures;
import fr.mirage.server.config.MirageProperties;
import fr.mirage.server.storage.CampaignRegistry;
import fr.mirage.server.storage.ClickHouseStore;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test fonctionnel de bout en bout des routes Camel : extraction →
 * validation → consolidation sur une campagne réelle (fixture), avec
 * gestion des erreurs (campagne inconnue → résultat d'échec, pas
 * d'exception). Les ingestions de bases sont neutralisées (ClickHouse
 * désactivé, registre PostgreSQL sur une adresse morte : les échecs y sont
 * tolérés par conception).
 */
class EtlRoutesTest {


    private CamelContext context;
    private ProducerTemplate template;
    private Path resultsRoot;
    private Path workspace;

    @BeforeEach
    void setUp(@TempDir Path tempDir) throws Exception {
        resultsRoot = tempDir.resolve("results");
        workspace = tempDir.resolve("workspace");
        TestFixtures.writeMinimalCampaign(resultsRoot.resolve(TestFixtures.FIXTURE_ID));

        CampaignScanService scanService = new CampaignScanService(
                new MirageProperties(resultsRoot, workspace, MirageProperties.Etl.DEFAULTS));

        // registre PostgreSQL neutralisé : adresse morte, chaque appel échoue vite et est toléré
        DriverManagerDataSource dead = new DriverManagerDataSource();
        dead.setUrl("jdbc:postgresql://127.0.0.1:1/mirage");
        CampaignRegistry registry = new CampaignRegistry(new JdbcTemplate(dead), JsonSupport.mapper());

        // ClickHouse désactivé : l'étape d'ingestion est sautée
        MirageProperties chProperties = new MirageProperties(resultsRoot, workspace,
                new MirageProperties.Etl(false, "jdbc:clickhouse://localhost:8123/default", "default", "", true, false, 300));
        ClickHouseStore clickHouseStore = new ClickHouseStore(chProperties);

        EtlRoutes routes = new EtlRoutes(
                new ParseCampaignProcessor(scanService),
                new CheckCampaignProcessor(),
                new ConsolidateProcessor(new MirageProperties(resultsRoot, workspace, MirageProperties.Etl.DEFAULTS)),
                new ClickHouseIngestProcessor(clickHouseStore),
                new PostgresUpsertProcessor(registry),
                new DiscoverCampaignsProcessor(scanService, registry));

        context = new DefaultCamelContext();
        java.util.Properties initialProperties = new java.util.Properties();
        initialProperties.setProperty("mirage.etl.discovery-enabled", "false");
        context.getPropertiesComponent().setInitialProperties(initialProperties);
        context.addRoutes(routes);
        context.start();
        template = context.createProducerTemplate();
    }

    @AfterEach
    void tearDown() {
        if (context != null) {
            context.stop();
        }
    }

    @Test
    void etlCompletSurCampagneValide() {
        EtlRunResult result = template.requestBodyAndHeader(
                EtlRoutes.DIRECT_ETL_RUN, TestFixtures.FIXTURE_ID,
                ParseCampaignProcessor.HEADER_CAMPAIGN_ID, TestFixtures.FIXTURE_ID,
                EtlRunResult.class);

        assertTrue(result.success(), "message : " + result.message());
        assertEquals(TestFixtures.FIXTURE_ID, result.campaignId());
        assertEquals("rcng-extended", result.profile());
        assertTrue(result.issueCount() > 0, "les contrôles qualité ont été exécutés");
        assertEquals(0, result.failCount(), "aucun échec de contrôle sur la fixture");

        // la consolidation a été écrite dans l'espace de travail (jamais dans la campagne)
        Path consolidated = workspace.resolve("staging").resolve(TestFixtures.FIXTURE_ID).resolve("consolidated-results.csv");
        assertTrue(Files.isRegularFile(consolidated));
        assertTrue(Files.isRegularFile(workspace.resolve("staging").resolve(TestFixtures.FIXTURE_ID).resolve("quality.json")));
    }

    @Test
    void campagneInconnueDonneUnResultatDEchec() {
        EtlRunResult result = template.requestBodyAndHeader(
                EtlRoutes.DIRECT_ETL_RUN, "campagne-inexistante",
                ParseCampaignProcessor.HEADER_CAMPAIGN_ID, "campagne-inexistante",
                EtlRunResult.class);

        assertFalse(result.success());
        assertTrue(result.message().contains("Campagne inconnue"), result.message());
    }
}
