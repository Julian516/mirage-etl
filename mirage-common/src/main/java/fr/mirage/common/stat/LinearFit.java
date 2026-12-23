package fr.mirage.common.stat;

import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.model.CampaignReport;
import org.hipparchus.stat.regression.SimpleRegression;

/**
 * Modèle linéaire simple (moindres carrés, Hipparchus) :
 * {@code y = pente · x + ordonnée}, avec coefficient de détermination R².
 */
public record LinearFit(double slope, double intercept, double rSquare, int n) {

    public static LinearFit fit(double[] x, double[] y) {
        if (x.length != y.length || x.length < 2) {
            return new LinearFit(Double.NaN, Double.NaN, Double.NaN, Math.min(x.length, y.length));
        }
        SimpleRegression regression = new SimpleRegression();
        for (int i = 0; i < x.length; i++) {
            if (!Double.isNaN(x[i]) && !Double.isNaN(y[i])) {
                regression.addData(x[i], y[i]);
            }
        }
        if (regression.getN() < 2) {
            return new LinearFit(Double.NaN, Double.NaN, Double.NaN, (int) regression.getN());
        }
        double rSquare;
        try {
            rSquare = regression.getRSquare();
        } catch (Exception e) {
            rSquare = Double.NaN;
        }
        return new LinearFit(regression.getSlope(), regression.getIntercept(), rSquare, (int) regression.getN());
    }

    /** Valeur prédite par le modèle. */
    public double predict(double x) {
        return slope * x + intercept;
    }

    /** Durée totale de crackage déclarée par le rapport de campagne (repli : métriques). */
    public static double crackWallSeconds(CampaignScan scan) {
        CampaignReport.Aggregates aggregates = scan.report() != null ? scan.report().aggregates() : null;
        if (aggregates != null && aggregates.crackWallSeconds() != null) {
            return aggregates.crackWallSeconds();
        }
        var execution = scan.executions().get("crack");
        return execution != null && execution.elapsedSeconds() != null ? execution.elapsedSeconds() : Double.NaN;
    }
}
