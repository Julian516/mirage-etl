package fr.mirage.server.storage;

import fr.mirage.common.model.ExecutionRecord;
import fr.mirage.server.config.MirageProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.clickhouse.ClickHouseContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Ingestion ClickHouse dans un vrai conteneur : schéma, exécutions,
 * métriques, résultats de crackage (ré-ingestion idempotente).
 */
@Testcontainers(disabledWithoutDocker = true)
class ClickHouseStoreIT {

    @Container
    static final ClickHouseContainer CLICKHOUSE =
            new ClickHouseContainer(DockerImageName.parse("clickhouse/clickhouse-server:24.8-alpine"));

    @Test
    void ingestionCompleteEtIdempotente(@TempDir Path tempDir) throws Exception {
        String url = "jdbc:clickhouse://" + CLICKHOUSE.getHost() + ":" + CLICKHOUSE.getMappedPort(8123) + "/default";
        MirageProperties properties = new MirageProperties(Path.of("/tmp"), tempDir,
                new MirageProperties.Etl(true, url, "default", "", true, false, 300));
        ClickHouseStore store = new ClickHouseStore(properties);

        Path csv = tempDir.resolve("results.csv");
        Files.writeString(csv, "row,status\n1,found\n2,missing\n3,found\n");

        store.saveCrackResults("camp-x", "worker-0", csv);
        store.saveCrackResults("camp-x", "merged", csv);
        // ré-ingestion : ReplacingMergeTree remplace, pas de doublon à terme
        store.saveCrackResults("camp-x", "worker-0", csv);

        store.saveExecutions("camp-x", Map.of(
                "gen", new ExecutionRecord(OffsetDateTime.now(), OffsetDateTime.now(), 1.0, 0, "COMPLETED"),
                "crack", new ExecutionRecord(OffsetDateTime.now(), OffsetDateTime.now(), 0.5, 0, "COMPLETED")));

        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, "default", ""));
        // FINAL : ReplacingMergeTree — l'état consolidé (ré-ingestion remplacée)
        int inserted = jdbc.queryForObject(
                "SELECT count() FROM mirage.crack_results FINAL WHERE campaign_id = 'camp-x'", Integer.class);
        assertEquals(6, inserted, "3 lignes × 2 ingérés (worker-0 + merged), ré-ingestion remplacée par le moteur");

        int found = jdbc.queryForObject(
                "SELECT countIf(status = 'found') FROM mirage.crack_results FINAL WHERE campaign_id = 'camp-x' AND worker = 'worker-0'",
                Integer.class);
        assertEquals(2, found);

        int executions = jdbc.queryForObject(
                "SELECT count() FROM mirage.execution_records WHERE campaign_id = 'camp-x'", Integer.class);
        assertEquals(2, executions);
    }
}
