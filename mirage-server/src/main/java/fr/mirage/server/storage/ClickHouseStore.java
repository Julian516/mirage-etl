package fr.mirage.server.storage;

import fr.mirage.common.model.CampaignMetadata;
import fr.mirage.common.model.CampaignReport;
import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.model.CampaignScan.CrackResultsSummary;
import fr.mirage.common.model.CampaignScan.WorkerRun;
import fr.mirage.common.model.ExecutionRecord;
import fr.mirage.common.model.RunMetrics;
import fr.mirage.server.config.MirageProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Ingestion ClickHouse des données scientifiques de campagne.
 *
 * <p>Tables (base {@code mirage}) :
 * <ul>
 *   <li>{@code execution_records} — exécution des étapes ;</li>
 *   <li>{@code worker_metrics} — télémétrie rcng.run.v1 par worker et par outil ;</li>
 *   <li>{@code crack_results} — résultats de crackage (workers + consolidation) ;</li>
 *   <li>{@code campaign_aggregates} — agrégats du rapport de campagne.</li>
 * </ul>
 * Les tables utilisent {@code ReplacingMergeTree} : la ré-exécution de l'ETL
 * remplace les lignes existantes sans dupliquer (idempotence).
 */
@Component
public class ClickHouseStore {

    private static final Logger log = LoggerFactory.getLogger(ClickHouseStore.class);

    private final JdbcTemplate jdbc;
    private final boolean enabled;

    public ClickHouseStore(MirageProperties properties) {
        this.enabled = properties.etl().clickhouseEnabled();
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setUrl(properties.etl().clickhouseUrl());
        dataSource.setUsername(properties.etl().clickhouseUser());
        dataSource.setPassword(properties.etl().clickhousePassword());
        Properties connectionProperties = new Properties();
        connectionProperties.setProperty("socket_timeout", "300000");
        dataSource.setConnectionProperties(connectionProperties);
        this.jdbc = new JdbcTemplate(dataSource);
        if (enabled) {
            initializeSchema();
        } else {
            log.info("Ingestion ClickHouse désactivée (mirage.etl.clickhouse-enabled=false)");
        }
    }

    /** L'ingestion est-elle activée ? */
    public boolean isEnabled() {
        return enabled;
    }

    /** Sonde la base (utilisé par l'endpoint de santé). */
    public void probe() {
        if (!enabled) {
            throw new IllegalStateException("ClickHouse désactivé");
        }
        jdbc.queryForObject("SELECT 1", Integer.class);
    }

    /** Crée la base et les tables si nécessaire. */
    private void initializeSchema() {
        try {
            jdbc.execute("CREATE DATABASE IF NOT EXISTS mirage");
            jdbc.execute("""
                    CREATE TABLE IF NOT EXISTS mirage.execution_records
                    (
                        campaign_id     String,
                        step            String,
                        started_utc     DateTime64(6, 'UTC'),
                        finished_utc    Nullable(DateTime64(6, 'UTC')),
                        elapsed_seconds Nullable(Float64),
                        exit_code       Nullable(Int32),
                        status          String,
                        ingested_at     DateTime64(6, 'UTC') DEFAULT now64(6)
                    ) ENGINE = ReplacingMergeTree ORDER BY (campaign_id, step)
                    """);
            jdbc.execute("""
                    CREATE TABLE IF NOT EXISTS mirage.worker_metrics
                    (
                        campaign_id    String,
                        worker         String,
                        tool           String,
                        schema         String,
                        status         String,
                        exit_code      Nullable(Int32),
                        wall_seconds   Nullable(Float64),
                        cpu_seconds    Nullable(Float64),
                        peak_rss_bytes Nullable(Int64),
                        threads        Nullable(Int32),
                        counters       Map(String, Float64),
                        measurements   Map(String, Float64),
                        throughput_ps  Nullable(Float64),
                        ingested_at    DateTime64(6, 'UTC') DEFAULT now64(6)
                    ) ENGINE = ReplacingMergeTree ORDER BY (campaign_id, worker, tool)
                    """);
            jdbc.execute("""
                    CREATE TABLE IF NOT EXISTS mirage.crack_results
                    (
                        campaign_id String,
                        worker      String,
                        row_number  UInt32,
                        status      Enum8('found' = 1, 'missing' = 2),
                        ingested_at DateTime64(6, 'UTC') DEFAULT now64(6)
                    ) ENGINE = ReplacingMergeTree ORDER BY (campaign_id, worker, row_number)
                    """);
            jdbc.execute("""
                    CREATE TABLE IF NOT EXISTS mirage.campaign_aggregates
                    (
                        campaign_id         String,
                        workers             Nullable(Int32),
                        chains_per_worker   Nullable(Int64),
                        total_chains        Nullable(Int64),
                        chain_length        Nullable(Int32),
                        space               Nullable(Int64),
                        targets_total       Nullable(Int64),
                        targets_found       Nullable(Int64),
                        targets_found_pct   Nullable(Float64),
                        false_alarms        Nullable(Int64),
                        crack_wall_seconds  Nullable(Float64),
                        crack_peak_rss      Nullable(Int64),
                        ingested_at         DateTime64(6, 'UTC') DEFAULT now64(6)
                    ) ENGINE = ReplacingMergeTree ORDER BY campaign_id
                    """);
            log.info("Schéma ClickHouse prêt (base mirage)");
        } catch (Exception e) {
            log.warn("ClickHouse indisponible au démarrage : {}", e.getMessage());
        }
    }

    /** Ingère les exécutions d'étapes. */
    public void saveExecutions(String campaignId, Map<String, ExecutionRecord> executions) {
        for (Map.Entry<String, ExecutionRecord> entry : executions.entrySet()) {
            ExecutionRecord record = entry.getValue();
            jdbc.update("""
                    INSERT INTO mirage.execution_records
                        (campaign_id, step, started_utc, finished_utc, elapsed_seconds, exit_code, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    campaignId,
                    entry.getKey(),
                    record.startedUtc(),
                    record.finishedUtc(),
                    record.elapsedSeconds(),
                    record.exitCode(),
                    record.status());
        }
    }

    /** Ingère la télémétrie d'un worker et d'un outil. */
    public void saveWorkerMetrics(String campaignId, String worker, RunMetrics metrics) {
        if (metrics == null) {
            return;
        }
        jdbc.update("""
                INSERT INTO mirage.worker_metrics
                    (campaign_id, worker, tool, schema, status, exit_code, wall_seconds, cpu_seconds,
                     peak_rss_bytes, threads, counters, measurements, throughput_ps)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                campaignId,
                worker,
                metrics.tool(),
                metrics.schema(),
                metrics.status(),
                metrics.exitCode(),
                metrics.wallSeconds(),
                metrics.cpuSeconds(),
                metrics.peakRssBytes(),
                metrics.threadsRequested(),
                metrics.counters(),
                metrics.measurements(),
                metrics.throughput() != null ? metrics.throughput().perSecond() : null);
    }

    /**
     * Ingère un fichier {@code results.csv} (workers ou consolidation) par lots.
     * La lecture est en flux : aucun chargement complet en mémoire.
     */
    public void saveCrackResults(String campaignId, String worker, Path resultsCsv) {
        DataSource dataSource = jdbc.getDataSource();
        if (dataSource == null) {
            throw new IllegalStateException("DataSource ClickHouse non initialisée");
        }
        try (Connection connection = dataSource.getConnection();
             BufferedReader reader = Files.newBufferedReader(resultsCsv, StandardCharsets.UTF_8)) {
            String sql = "INSERT INTO mirage.crack_results (campaign_id, worker, row_number, status) VALUES (?, ?, ?, ?)";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                String header = reader.readLine();
                if (header == null || !header.trim().startsWith("row")) {
                    throw new IllegalStateException("En-tête de CSV invalide dans " + resultsCsv);
                }
                int batch = 0;
                String line;
                while ((line = reader.readLine()) != null) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty()) {
                        continue;
                    }
                    int comma = trimmed.indexOf(',');
                    if (comma < 0) {
                        throw new IllegalStateException("Ligne de CSV sans virgule dans " + resultsCsv);
                    }
                    int row = Integer.parseInt(trimmed.substring(0, comma).trim());
                    String status = trimmed.substring(comma + 1).trim().toLowerCase(Locale.ROOT);
                    statement.setString(1, campaignId);
                    statement.setString(2, worker);
                    statement.setInt(3, row);
                    statement.setString(4, status);
                    statement.addBatch();
                    if (++batch >= 50_000) {
                        statement.executeBatch();
                        batch = 0;
                    }
                }
                if (batch > 0) {
                    statement.executeBatch();
                }
            }
        } catch (IllegalStateException e) {
            // erreur de format des données : pas de nouvelle tentative
            throw e;
        } catch (Exception e) {
            throw new org.springframework.dao.DataAccessResourceFailureException(
                    "Ingestion ClickHouse impossible pour " + resultsCsv + " : " + e.getMessage());
        }
    }

    /** Ingère les agrégats du rapport de campagne. */
    public void saveAggregates(CampaignScan scan) {
        CampaignReport.Aggregates aggregates = scan.report() != null ? scan.report().aggregates() : null;
        CampaignMetadata metadata = scan.metadata();
        if (aggregates == null && metadata == null) {
            return;
        }
        jdbc.update("""
                INSERT INTO mirage.campaign_aggregates
                    (campaign_id, workers, chains_per_worker, total_chains, chain_length, space,
                     targets_total, targets_found, targets_found_pct, false_alarms, crack_wall_seconds, crack_peak_rss)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                scan.campaignId(),
                aggregates != null ? aggregates.workers() : metadata.workers(),
                aggregates != null ? aggregates.chainsPerWorker() : metadata.chainsPerWorker(),
                aggregates != null ? aggregates.totalChains() : metadata.totalChains(),
                aggregates != null ? aggregates.chainLength() : metadata.chainLength(),
                aggregates != null ? aggregates.space() : metadata.space(),
                aggregates != null ? aggregates.targetsTotal() : null,
                aggregates != null ? aggregates.targetsFound() : null,
                aggregates != null ? aggregates.targetsFoundPct() : null,
                aggregates != null ? aggregates.falseAlarms() : null,
                aggregates != null ? aggregates.crackWallSeconds() : null,
                aggregates != null ? aggregates.crackPeakRssBytes() : null);
    }

    /** Journalise la synthèse de consolidation pour le suivi applicatif. */
    public void saveConsolidation(String campaignId, CrackResultsSummary merged) {
        log.info("Consolidation {} : {} found / {} missing / {} lignes ({} %)",
                campaignId, merged.found(), merged.missing(), merged.rows(),
                String.format(Locale.ROOT, "%.3f", merged.foundPct()));
    }
}
