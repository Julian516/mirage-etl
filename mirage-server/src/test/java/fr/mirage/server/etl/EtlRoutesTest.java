package fr.mirage.server.etl;

import fr.mirage.common.io.JsonSupport;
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

    private static final String FIXTURE = "job-test_sha256_L5_M10_20261223T000000Z";

    private CamelContext context;
    private ProducerTemplate template;
    private Path resultsRoot;
    private Path workspace;

    @BeforeEach
    void setUp(@TempDir Path tempDir) throws Exception {
        resultsRoot = tempDir.resolve("results");
        workspace = tempDir.resolve("workspace");
        writeFixture(resultsRoot.resolve(FIXTURE));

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
                EtlRoutes.DIRECT_ETL_RUN, FIXTURE,
                ParseCampaignProcessor.HEADER_CAMPAIGN_ID, FIXTURE,
                EtlRunResult.class);

        assertTrue(result.success(), "message : " + result.message());
        assertEquals(FIXTURE, result.campaignId());
        assertEquals("rcng-extended", result.profile());
        assertTrue(result.issueCount() > 0, "les contrôles qualité ont été exécutés");
        assertEquals(0, result.failCount(), "aucun échec de contrôle sur la fixture");

        // la consolidation a été écrite dans l'espace de travail (jamais dans la campagne)
        Path consolidated = workspace.resolve("staging").resolve(FIXTURE).resolve("consolidated-results.csv");
        assertTrue(Files.isRegularFile(consolidated));
        assertTrue(Files.isRegularFile(workspace.resolve("staging").resolve(FIXTURE).resolve("quality.json")));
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

    /** Fixture : campagne minimale cohérente (1 worker, 3 cibles, 2 trouvées). */
    private static void writeFixture(Path dir) throws Exception {
        Files.createDirectories(dir.resolve("worker-0"));
        Files.createDirectories(dir.resolve("crack").resolve("worker-0"));

        Files.writeString(dir.resolve("metadata.json"), """
                {
                  "campaign_id": "%s",
                  "created_utc": "2026-12-23T00:00:00+00:00",
                  "engine": {"git_commit": null, "git_branch": null},
                  "binaries_sha256": {"rtgen_sha256": "a", "rtsort_sha256": "a", "rcrack_sha256": "a", "rtdump_sha256": "a"},
                  "algorithm": "sha256",
                  "charset": "loweralpha",
                  "plaintext_min": 5,
                  "plaintext_max": 5,
                  "index": 0,
                  "space": 11881376,
                  "chain_length": 5,
                  "chains_per_worker": 10,
                  "total_chains": 10,
                  "threads_per_worker": 1,
                  "workers": 1,
                  "start_chain_rule": "rank * chains_per_worker",
                  "coverage": true,
                  "time_limit": "00:30:00",
                  "memory_limit_mib": 5120,
                  "telemetry": {"metrics_json": true, "prometheus": false, "interval_seconds": 5},
                  "crack_mode": "distributed-per-table"
                }
                """.formatted(FIXTURE));

        Files.writeString(dir.resolve("worker-0").resolve("metrics.json"), """
                {"schema":"rcng.run.v1","tool":"rtgen","status":"success","exit_code":0,
                 "wall_seconds":1.0,"cpu_seconds":1.0,"peak_rss_bytes":1000,"memory_limit_bytes":5368709120,
                 "threads_requested":1,
                 "parameters":{},"measurements":{},
                 "counters":{"chains_completed":10,"chains_started":10,"hashes":50,"positions_visited":50,
                             "reductions":50,"revisits":1,"unique_hashed":49,"unique_visited":49},
                 "throughput":{"unit":"hashes","count":50,"per_second":50.0}}
                """);

        Files.writeString(dir.resolve("execution-gen.json"),
                "{\"started_utc\":\"2026-12-23T00:00:01Z\",\"finished_utc\":\"2026-12-23T00:00:02Z\",\"elapsed_seconds\":1.0,\"exit_code\":0,\"status\":\"COMPLETED\"}");
        Files.writeString(dir.resolve("execution-crack.json"),
                "{\"started_utc\":\"2026-12-23T00:00:03Z\",\"finished_utc\":\"2026-12-23T00:00:04Z\",\"elapsed_seconds\":1.0,\"exit_code\":0,\"status\":\"COMPLETED\"}");
        Files.writeString(dir.resolve("status"), "COMPLETED\n");
        Files.writeString(dir.resolve("status-gen"), "COMPLETED\n");
        Files.writeString(dir.resolve("status-crack"), "COMPLETED\n");

        Files.writeString(dir.resolve("crack").resolve("worker-0").resolve("results.csv"),
                "row,status\n1,found\n2,missing\n3,found\n");
        Files.writeString(dir.resolve("crack").resolve("worker-0").resolve("metrics.json"), """
                {"schema":"rcng.run.v1","tool":"rcrack","status":"success","exit_code":0,
                 "wall_seconds":0.5,"cpu_seconds":0.5,"peak_rss_bytes":1000,"memory_limit_bytes":5368709120,
                 "threads_requested":1,
                 "parameters":{},"measurements":{},
                 "counters":{"rows_processed":3,"targets_found":2,"targets_total":3,"false_alarms":1},
                 "throughput":{"unit":"corpus_rows","count":3,"per_second":6.0}}
                """);
    }
}
