package fr.mirage.common.stat;

import org.hipparchus.stat.descriptive.DescriptiveStatistics;

/**
 * Statistiques descriptives d'une série de mesures : effectif, étendue,
 * tendance centrale (moyenne, médiane, quartiles) et dispersion
 * (variance, écart-type). Calcul Hipparchus.
 */
public record StatSummary(
        int n,
        double min,
        double max,
        double mean,
        double std,
        double variance,
        double median,
        double p25,
        double p75) {

    public static final StatSummary EMPTY = new StatSummary(0, 0, 0, 0, 0, 0, 0, 0, 0);

    public static StatSummary of(double[] values) {
        if (values == null || values.length == 0) {
            return EMPTY;
        }
        DescriptiveStatistics stats = new DescriptiveStatistics();
        for (double value : values) {
            if (!Double.isNaN(value)) {
                stats.addValue(value);
            }
        }
        if (stats.getN() == 0) {
            return EMPTY;
        }
        return new StatSummary(
                (int) stats.getN(),
                stats.getMin(),
                stats.getMax(),
                stats.getMean(),
                stats.getStandardDeviation(),
                stats.getVariance(),
                stats.getPercentile(50),
                stats.getPercentile(25),
                stats.getPercentile(75));
    }

    /** Coefficient de variation (dispersion relative, en %). */
    public double coefficientOfVariation() {
        return mean == 0 ? 0 : 100.0 * std / mean;
    }
}
