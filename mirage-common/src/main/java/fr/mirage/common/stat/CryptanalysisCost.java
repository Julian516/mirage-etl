package fr.mirage.common.stat;

import fr.mirage.common.model.CampaignScan;

import java.util.List;

/**
 * Coût de la cryptanalyse d'une campagne :
 * <ul>
 *   <li>{@code meanStepCostSeconds} — coût moyen d'un pas de marche
 *       (Σ temps de cryptanalyse / Σ pas), la métrique comparative de
 *       référence entre algorithmes ;</li>
 *   <li>{@code perWorkerFit} — régression temps/pas par worker. Les workers
 *       d'une campagne sont volontairement homogènes : la dispersion est
 *       du bruit, le R² peut être faible (résultat attendu et honnête).</li>
 * </ul>
 */
public record CryptanalysisCost(double meanStepCostSeconds, LinearFit perWorkerFit) {

    public static CryptanalysisCost analyze(CampaignScan scan, List<RcrackLogStats> crackLog) {
        double totalSeconds = 0;
        double totalSteps = 0;
        double[] steps = new double[crackLog.size()];
        double[] seconds = new double[crackLog.size()];
        int i = 0;
        for (RcrackLogStats worker : crackLog) {
            totalSeconds += worker.cryptanalysisSeconds();
            totalSteps += worker.chainWalkSteps();
            steps[i] = worker.chainWalkSteps();
            seconds[i] = worker.cryptanalysisSeconds();
            i++;
        }
        double meanStepCost = totalSteps > 0 ? totalSeconds / totalSteps : Double.NaN;
        return new CryptanalysisCost(meanStepCost, LinearFit.fit(steps, seconds));
    }
}
