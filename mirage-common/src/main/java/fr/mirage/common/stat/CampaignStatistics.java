package fr.mirage.common.stat;

import fr.mirage.common.model.CampaignScan;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Statistiques scientifiques complètes d'une campagne : descriptives par
 * outil, efficacité du crackage, espace effectif, modèle de coût de la
 * cryptanalyse.
 */
public record CampaignStatistics(
        String campaignId,
        Map<String, WorkersStatsAnalyzer.ToolStats> byTool,
        StatSummary crackFoundPerWorker,
        StatSummary crackFalseAlarmsPerWorker,
        List<RcrackLogStats> crackLog,
        CrackEfficiency efficiency,
        EffectiveSpaceEstimator.EffectiveSpaceEstimate effectiveSpace,
        CryptanalysisCost cryptanalysisCost) {

    public static CampaignStatistics analyze(CampaignScan scan) throws IOException {
        List<RcrackLogStats> crackLog = RcrackLogStats.parse(scan.path().resolve("crack"));

        double[] found = new double[scan.workers().size()];
        double[] falseAlarms = new double[scan.workers().size()];
        int i = 0;
        for (CampaignScan.WorkerRun worker : scan.workers()) {
            found[i] = worker.crackResults() == null ? Double.NaN : worker.crackResults().found();
            falseAlarms[i] = worker.crackMetrics() == null
                    ? Double.NaN : worker.crackMetrics().counter("false_alarms", -1.0);
            i++;
        }

        return new CampaignStatistics(
                scan.campaignId(),
                WorkersStatsAnalyzer.byTool(scan),
                StatSummary.of(found),
                StatSummary.of(falseAlarms),
                crackLog,
                CrackEfficiency.analyze(scan),
                EffectiveSpaceEstimator.estimate(scan),
                CryptanalysisCost.analyze(scan, crackLog));
    }
}
