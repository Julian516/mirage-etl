package fr.mirage.common.stat;

import fr.mirage.common.model.CampaignScan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Comparaison scientifique de plusieurs campagnes : chaque métrique est
 * alignée sur les campagnes (ordre des paramètres d'entrée).
 */
public record CampaignComparison(List<String> campaigns, List<MetricRow> metrics) {

    public record MetricRow(String metric, String label, String unit, List<Double> values) {
    }

    public static CampaignComparison compare(List<CampaignScan> scans) {
        List<String> campaignIds = scans.stream().map(CampaignScan::campaignId).toList();
        List<CrackEfficiency> efficiencies = scans.stream().map(CrackEfficiency::analyze).toList();

        List<MetricRow> metrics = new ArrayList<>();
        metrics.add(metric("foundPct", "Cibles retrouvées", "%",
                efficiencies, e -> e.foundPct()));
        metrics.add(metric("secondsPerRow", "Temps de cryptanalyse par ligne", "s/ligne",
                efficiencies, e -> e.secondsPerRow()));
        metrics.add(metric("falseAlarmsPerRow", "Fausses alarmes par ligne", "",
                efficiencies, e -> e.falseAlarmsPerRow()));
        metrics.add(metric("wallSeconds", "Durée totale du crackage", "s",
                efficiencies, e -> e.wallSeconds()));
        metrics.add(metric("peakRssBytes", "Mémoire vive maximale", "octets",
                efficiencies, e -> (double) e.peakRssBytes()));
        metrics.add(metric("memoryTimePerRow", "Produit temps × mémoire par ligne", "o·s/ligne",
                efficiencies, e -> e.memoryTimeProductPerRow()));
        metrics.add(metric("chainLength", "Longueur de chaîne", "",
                scans, s -> s.metadata() != null && s.metadata().chainLength() != null
                        ? s.metadata().chainLength() : Double.NaN));
        metrics.add(metric("space", "Espace déclaré", "",
                scans, s -> s.metadata() != null && s.metadata().space() != null
                        ? s.metadata().space() : Double.NaN));
        metrics.add(metric("workers", "Workers", "",
                scans, s -> s.metadata() != null && s.metadata().workers() != null
                        ? s.metadata().workers() : Double.NaN));
        return new CampaignComparison(campaignIds, metrics);
    }

    private static <T> MetricRow metric(String id, String label, String unit,
                                        List<T> sources, Function<T, Double> extractor) {
        List<Double> values = sources.stream().map(extractor).toList();
        return new MetricRow(id, label, unit, values);
    }

    /** Tableau pivoté « métrique × campagne », prêt à afficher. */
    public List<Map<String, Object>> asRows() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (MetricRow metric : metrics) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("metric", metric.metric());
            row.put("label", metric.label());
            row.put("unit", metric.unit());
            for (int i = 0; i < campaigns.size(); i++) {
                row.put(campaigns.get(i), metric.values().get(i));
            }
            rows.add(row);
        }
        return rows;
    }

    /** Résumé texte lisible (console, journaux). */
    public String render() {
        StringBuilder builder = new StringBuilder();
        for (MetricRow metric : metrics) {
            builder.append(String.format(Locale.ROOT, "%-45s", metric.label()));
            for (Double value : metric.values()) {
                builder.append(String.format(Locale.ROOT, "  %12.4g %-8s", value, metric.unit()));
            }
            builder.append(System.lineSeparator());
        }
        return builder.toString();
    }
}
