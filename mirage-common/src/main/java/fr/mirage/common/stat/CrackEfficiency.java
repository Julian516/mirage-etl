package fr.mirage.common.stat;

import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.model.CampaignScan.CrackResultsSummary;

/**
 * Efficacité du crackage d'une campagne : taux de réussite, fausses alarmes
 * par ligne, temps par ligne et produit temps–mémoire par ligne
 * (le compromis central des tables arc-en-ciel).
 */
public record CrackEfficiency(
        long rows,
        long found,
        double foundPct,
        long falseAlarms,
        double falseAlarmsPerRow,
        double wallSeconds,
        double secondsPerRow,
        long peakRssBytes,
        double memoryTimeProductPerRow) {

    public static CrackEfficiency analyze(CampaignScan scan) {
        CrackResultsSummary merged = scan.crack() != null ? scan.crack().merged() : null;
        if (merged == null || merged.rows() == 0) {
            return new CrackEfficiency(0, 0, 0, 0, 0, Double.NaN, Double.NaN, 0, Double.NaN);
        }
        long falseAlarms = 0;
        for (CampaignScan.WorkerRun worker : scan.workers()) {
            if (worker.crackMetrics() != null) {
                falseAlarms += worker.crackMetrics().counter("false_alarms", 0L);
            }
        }
        double wallSeconds = LinearFit.crackWallSeconds(scan);
        long peakRss = scan.report() != null && scan.report().aggregates() != null
                && scan.report().aggregates().crackPeakRssBytes() != null
                ? scan.report().aggregates().crackPeakRssBytes() : 0;
        double secondsPerRow = Double.isNaN(wallSeconds) ? Double.NaN : wallSeconds / merged.rows();
        return new CrackEfficiency(
                merged.rows(),
                merged.found(),
                merged.foundPct(),
                falseAlarms,
                (double) falseAlarms / merged.rows(),
                wallSeconds,
                secondsPerRow,
                peakRss,
                Double.isNaN(secondsPerRow) ? Double.NaN : peakRss * secondsPerRow);
    }
}
