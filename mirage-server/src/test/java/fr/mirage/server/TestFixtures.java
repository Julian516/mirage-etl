package fr.mirage.server;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Fixture de campagne minimale et cohérente (1 worker, 3 cibles, 2
 * trouvées), indépendante de test-data/ : utilisée par les tests
 * fonctionnels et d'intégration qui s'exécutent en CI.
 */
public final class TestFixtures {

    public static final String FIXTURE_ID = "job-test_sha256_L5_M10_20261223T000000Z";

    private TestFixtures() {
    }

    /** Écrit la campagne de référence dans {@code dir} (répertoire créé). */
    public static void writeMinimalCampaign(Path dir) throws Exception {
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
                """.formatted(FIXTURE_ID));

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
