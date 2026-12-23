package fr.mirage.server.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.quality.CheckIssue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Registre des campagnes et historique des traitements (PostgreSQL).
 *
 * <p>PostgreSQL gère la partie applicative : campagnes découvertes,
 * historique des exécutions ETL. Les données scientifiques, elles, vont
 * dans ClickHouse.
 */
@Component
public class CampaignRegistry {

    private static final Logger log = LoggerFactory.getLogger(CampaignRegistry.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public CampaignRegistry(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** Enregistre ou met à jour une campagne découverte. */
    public void upsertCampaign(CampaignScan scan) {
        try {
            jdbc.update("""
                    INSERT INTO campaign (campaign_id, path, profile, algorithm, charset, workers, status,
                                          discovered_at, scanned_at, metadata_json, report_json)
                    VALUES (?, ?, ?, ?, ?, ?, ?, now(), ?, CAST(? AS jsonb), CAST(? AS jsonb))
                    ON CONFLICT (campaign_id) DO UPDATE SET
                        path = EXCLUDED.path,
                        profile = EXCLUDED.profile,
                        algorithm = EXCLUDED.algorithm,
                        charset = EXCLUDED.charset,
                        workers = EXCLUDED.workers,
                        status = EXCLUDED.status,
                        scanned_at = EXCLUDED.scanned_at,
                        metadata_json = EXCLUDED.metadata_json,
                        report_json = EXCLUDED.report_json
                    """,
                    scan.campaignId(),
                    scan.path().toString(),
                    scan.profile().id(),
                    scan.metadata() != null ? scan.metadata().algorithm() : null,
                    scan.metadata() != null ? scan.metadata().charset() : null,
                    scan.metadata() != null ? scan.metadata().workers() : null,
                    scan.stepStatuses().getOrDefault("campaign", null) != null
                            ? scan.stepStatuses().get("campaign").name() : null,
                    OffsetDateTime.now(),
                    scan.metadata() != null ? mapper.writeValueAsString(scan.metadata()) : null,
                    scan.report() != null ? mapper.writeValueAsString(scan.report()) : null);
        } catch (Exception e) {
            log.warn("Registre PostgreSQL indisponible pour {} : {}", scan.campaignId(), e.getMessage());
        }
    }

    /** Enregistre ou met à jour une campagne découverte (version légère). */
    public void upsertDiscovered(String campaignId, String path, String profile) {
        try {
            jdbc.update("""
                    INSERT INTO campaign (campaign_id, path, profile, discovered_at)
                    VALUES (?, ?, ?, now())
                    ON CONFLICT (campaign_id) DO UPDATE SET
                        path = EXCLUDED.path,
                        profile = EXCLUDED.profile
                    """, campaignId, path, profile);
        } catch (Exception e) {
            log.warn("Registre PostgreSQL indisponible pour {} : {}", campaignId, e.getMessage());
        }
    }

    /** Ouvre une entrée d'historique de traitement. */
    public long beginRun(String campaignId, String step) {
        try {
            Long id = jdbc.queryForObject(
                    "INSERT INTO etl_run (campaign_id, step, status) VALUES (?, ?, 'RUNNING') RETURNING id",
                    Long.class, campaignId, step);
            return id == null ? -1 : id;
        } catch (Exception e) {
            log.warn("Historique PostgreSQL indisponible ({} / {}) : {}", campaignId, step, e.getMessage());
            return -1;
        }
    }

    /** Clôt une entrée d'historique de traitement. */
    public void finishRun(long runId, String status, String message) {
        if (runId < 0) {
            return;
        }
        try {
            jdbc.update("UPDATE etl_run SET status = ?, message = ?, finished_at = now() WHERE id = ?",
                    status, message, runId);
        } catch (Exception e) {
            log.warn("Historique PostgreSQL indisponible (run {}) : {}", runId, e.getMessage());
        }
    }

    /** Liste les campagnes du registre (liste vide si la base est indisponible). */
    public List<Map<String, Object>> listCampaigns() {
        try {
            return jdbc.queryForList("""
                    SELECT campaign_id, path, profile, algorithm, charset, workers, status,
                           discovered_at, scanned_at
                    FROM campaign ORDER BY discovered_at DESC
                    """);
        } catch (Exception e) {
            log.warn("Registre PostgreSQL indisponible (liste) : {}", e.getMessage());
            return List.of();
        }
    }

    /** Historique des traitements d'une campagne (ou global). */
    public List<Map<String, Object>> listRuns(String campaignId) {
        try {
            if (campaignId == null || campaignId.isBlank()) {
                return jdbc.queryForList(
                        "SELECT id, campaign_id, step, status, message, started_at, finished_at FROM etl_run ORDER BY id DESC LIMIT 200");
            }
            return jdbc.queryForList(
                    "SELECT id, campaign_id, step, status, message, started_at, finished_at FROM etl_run WHERE campaign_id = ? ORDER BY id DESC LIMIT 200",
                    campaignId);
        } catch (Exception e) {
            log.warn("Registre PostgreSQL indisponible (historique) : {}", e.getMessage());
            return List.of();
        }
    }

    /** Enregistre le résultat d'un contrôle qualité. */
    public void recordIssues(String campaignId, List<CheckIssue> issues) {
        try {
            int fail = (int) issues.stream().filter(i -> i.severity() == CheckIssue.Severity.FAIL).count();
            int warn = (int) issues.stream().filter(i -> i.severity() == CheckIssue.Severity.WARN).count();
            long id = beginRun(campaignId, "quality");
            finishRun(id, fail > 0 ? "FAILED" : "OK",
                    issues.size() + " contrôle(s), " + fail + " échec(s), " + warn + " avertissement(s)");
        } catch (Exception e) {
            log.warn("Enregistrement des contrôles impossible : {}", e.getMessage());
        }
    }
}
