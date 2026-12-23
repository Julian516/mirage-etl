package fr.mirage.common.stat;

import fr.mirage.common.model.CampaignScan;
import org.hipparchus.analysis.solvers.BrentSolver;

import java.util.ArrayList;
import java.util.List;

/**
 * Estimation de l'espace effectif des tables arc-en-ciel.
 *
 * <p>Modèle classique des tables parfaites : le nombre de positions
 * uniques visitées {@code u} après {@code t} positions parcourues suit
 * {@code u = N·(1 − e^(−t/N))}, où {@code N} est la taille de l'espace.
 * La résolution en {@code N} (Newton–Raphson, Hipparchus) par worker donne
 * l'espace <em>effectif</em> couvert par la fonction de réduction — à
 * comparer à l'espace déclaré ({@code metadata.space}).
 */
public final class EffectiveSpaceEstimator {

    private EffectiveSpaceEstimator() {
    }

    public static EffectiveSpaceEstimate estimate(CampaignScan scan) {
        List<WorkerSpaceEstimate> estimates = new ArrayList<>();
        double[] values = new double[scan.workers().size()];
        int i = 0;
        for (CampaignScan.WorkerRun worker : scan.workers()) {
            if (worker.genMetrics() == null) {
                continue;
            }
            double t = worker.genMetrics().counter("positions_visited", -1.0);
            double u = worker.genMetrics().counter("unique_visited", -1.0);
            double estimatedN = t > 0 && u > 0 && u < t ? solve(t, u) : Double.NaN;
            estimates.add(new WorkerSpaceEstimate(worker.name(), t, u, estimatedN));
            if (!Double.isNaN(estimatedN)) {
                values[i++] = estimatedN;
            }
        }
        double[] trimmed = java.util.Arrays.copyOf(values, i);
        StatSummary summary = StatSummary.of(trimmed);
        return new EffectiveSpaceEstimate(List.copyOf(estimates), summary);
    }

    /** Résout {@code N·(1 − e^(−t/N)) = u} par encadrement (Brent). */
    static double solve(double t, double u) {
        if (t <= 0 || u <= 0 || u >= t) {
            return Double.NaN;
        }
        try {
            // u ≤ N toujours, et f(t·1000) ≈ t − u > 0 : la racine est dans [u, t·1000]
            BrentSolver solver = new BrentSolver(1e-9);
            return solver.solve(200, n -> n * (1 - Math.exp(-t / n)) - u,
                    u, Math.max(u * 2, t * 1000));
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    public record WorkerSpaceEstimate(String worker, double positionsVisited, double uniqueVisited, double estimatedSpace) {
    }

    public record EffectiveSpaceEstimate(List<WorkerSpaceEstimate> workers, StatSummary summary) {
    }
}
