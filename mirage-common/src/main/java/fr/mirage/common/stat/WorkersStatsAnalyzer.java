package fr.mirage.common.stat;

import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.model.RunMetrics;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Statistiques descriptives des workers d'une campagne, par outil
 * (rtgen / rtsort / rcrack) : temps, CPU, mémoire, débit.
 */
public final class WorkersStatsAnalyzer {

    private WorkersStatsAnalyzer() {
    }

    /** Statistiques par outil, calculées sur l'ensemble des workers. */
    public static Map<String, ToolStats> byTool(CampaignScan scan) {
        Map<String, ToolStats> result = new LinkedHashMap<>();
        result.put("rtgen", aggregate(scan, true, false, false));
        result.put("rtsort", aggregate(scan, false, true, false));
        result.put("rcrack", aggregate(scan, false, false, true));
        return result;
    }

    private static ToolStats aggregate(CampaignScan scan, boolean gen, boolean sort, boolean crack) {
        double[] wall = new double[scan.workers().size()];
        double[] cpu = new double[scan.workers().size()];
        double[] rss = new double[scan.workers().size()];
        double[] throughput = new double[scan.workers().size()];
        int i = 0;
        for (CampaignScan.WorkerRun worker : scan.workers()) {
            RunMetrics metrics = gen ? worker.genMetrics() : sort ? worker.sortMetrics() : worker.crackMetrics();
            wall[i] = metrics == null ? Double.NaN : metrics.wallSeconds() == null ? Double.NaN : metrics.wallSeconds();
            cpu[i] = metrics == null ? Double.NaN : metrics.cpuSeconds() == null ? Double.NaN : metrics.cpuSeconds();
            rss[i] = metrics == null ? Double.NaN : metrics.peakRssBytes() == null ? Double.NaN : metrics.peakRssBytes();
            throughput[i] = metrics == null || metrics.throughput() == null || metrics.throughput().perSecond() == null
                    ? Double.NaN : metrics.throughput().perSecond();
            i++;
        }
        return new ToolStats(StatSummary.of(wall), StatSummary.of(cpu), StatSummary.of(rss), StatSummary.of(throughput));
    }

    /** Statistiques d'un outil sur les workers. */
    public record ToolStats(
            StatSummary wallSeconds,
            StatSummary cpuSeconds,
            StatSummary peakRssBytes,
            StatSummary throughputPerSecond) {
    }
}
