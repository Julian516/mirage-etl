package fr.mirage.common.model;

import fr.mirage.common.profile.CampaignProfile;
import fr.mirage.common.quality.CheckIssue;

import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Agrégat de tout ce qui peut être lu dans une campagne : métadonnées,
 * exécutions, statuts, workers, consolidation du crackage, rapports et
 * résultats des contrôles qualité.
 */
public record CampaignScan(
        String campaignId,
        Path path,
        CampaignProfile profile,
        CampaignMetadata metadata,
        Map<String, ExecutionRecord> executions,
        Map<String, StepStatus> stepStatuses,
        List<WorkerRun> workers,
        CrackConsolidation crack,
        CampaignReport report,
        CheckReport checkReport,
        List<CheckIssue> issues,
        long totalBytes,
        OffsetDateTime scannedAt) {

    /** Retourne une copie de la lecture avec les contrôles qualité rattachés. */
    public CampaignScan withIssues(List<CheckIssue> newIssues) {
        return new CampaignScan(campaignId, path, profile, metadata, executions, stepStatuses,
                workers, crack, report, checkReport, newIssues, totalBytes, scannedAt);
    }

    /** Ensemble des fichiers d'un worker de génération/tri. */
    public record WorkerRun(
            String name,
            RtTableFile table,
            TableParams params,
            TableSeal seal,
            Argon2TableConfig argon2,
            RunMetrics genMetrics,
            RunMetrics sortMetrics,
            RunMetrics crackMetrics,
            CrackResultsSummary crackResults) {
    }

    /** Comptage des statuts d'un {@code results.csv}. */
    public record CrackResultsSummary(long rows, long found, long missing) {

        public double foundPct() {
            return rows == 0 ? 0d : 100.0 * found / rows;
        }

        public static final CrackResultsSummary EMPTY = new CrackResultsSummary(0, 0, 0);
    }

    /** Consolidation de l'étape de crackage (union « found gagne »). */
    public record CrackConsolidation(
            Map<String, CrackResultsSummary> byWorker,
            CrackResultsSummary merged,
            String mergeRule) {
    }
}
