package fr.mirage.common.stat;

import fr.mirage.common.TestDataPaths;
import fr.mirage.common.io.CampaignScanParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Analyses scientifiques sur les campagnes réelles.
 */
class CampaignStatisticsTest {

    @Test
    void statistiquesDeLaCampagneSha256() throws Exception {
        CampaignStatistics stats = CampaignStatistics.analyze(
                CampaignScanParser.parse(TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN)));

        // descriptives des workers
        assertEquals(7, stats.byTool().get("rtgen").wallSeconds().n());
        double meanWall = stats.byTool().get("rtgen").wallSeconds().mean();
        assertTrue(meanWall > 95 && meanWall < 105, "moyenne ≈ 99 s : " + meanWall);
        assertTrue(stats.byTool().get("rtgen").wallSeconds().std() < 5,
                "workers homogènes : std=" + stats.byTool().get("rtgen").wallSeconds().std());

        // efficacité du crackage
        assertEquals(98.028, stats.efficiency().foundPct(), 1e-6);
        assertEquals(3626726, stats.efficiency().falseAlarms());
        assertEquals(36.26726, stats.efficiency().falseAlarmsPerRow(), 1e-6);
        assertTrue(stats.efficiency().secondsPerRow() > 0.0004 && stats.efficiency().secondsPerRow() < 0.0005,
                "≈ 445 µs/ligne : " + stats.efficiency().secondsPerRow());

        // espace effectif : la fonction de réduction couvre moins que l'espace déclaré
        EffectiveSpaceEstimator.EffectiveSpaceEstimate space = stats.effectiveSpace();
        assertEquals(7, space.workers().size());
        assertEquals(7, space.summary().n(), "les 7 workers sont estimables");
        double estimated = space.summary().mean();
        assertTrue(estimated > 200_000_000 && estimated < 240_000_000,
                "espace effectif ≈ 217 M < espace déclaré 268 M : " + estimated);

        // coût moyen de la cryptanalyse : ≈ 1,75 µs par pas de marche (sha256)
        CryptanalysisCost cost = stats.cryptanalysisCost();
        assertTrue(cost.meanStepCostSeconds() > 1.6e-6 && cost.meanStepCostSeconds() < 1.9e-6,
                "≈ 1,75 µs/pas : " + cost.meanStepCostSeconds());
        assertEquals(7, cost.perWorkerFit().n(),
                "la régression par worker existe même si le R² est faible (workers homogènes)");
    }

    @Test
    void statistiquesDeLaCampagneArgon2() throws Exception {
        CampaignStatistics stats = CampaignStatistics.analyze(
                CampaignScanParser.parse(TestDataPaths.campaign(TestDataPaths.ARGON2_CAMPAIGN)));

        // efficacité : argon2 est extrêmement coûteux par ligne
        assertEquals(50.0, stats.efficiency().foundPct(), 1e-9);
        assertEquals(36, stats.efficiency().falseAlarms());
        assertTrue(stats.efficiency().secondsPerRow() > 2800 && stats.efficiency().secondsPerRow() < 2950,
                "≈ 2 876 s/ligne : " + stats.efficiency().secondsPerRow());

        // espace effectif : estimable et inférieur à l'espace déclaré
        double estimated = stats.effectiveSpace().summary().mean();
        assertTrue(estimated > 0 && estimated < 11_881_376,
                "espace effectif < espace déclaré (11 881 376) : " + estimated);

        // coût moyen de la cryptanalyse : ≈ 1,1 s par pas de marche (argon2 à 256 Mio)
        CryptanalysisCost cost = stats.cryptanalysisCost();
        assertTrue(cost.meanStepCostSeconds() > 0.8 && cost.meanStepCostSeconds() < 1.4,
                "≈ 1,1 s/pas : " + cost.meanStepCostSeconds());
        assertEquals(7, cost.perWorkerFit().n());
    }

    @Test
    void regressionLineaireExacte() {
        LinearFit fit = LinearFit.fit(new double[]{1, 2, 3, 4}, new double[]{3, 5, 7, 9});
        assertEquals(2, fit.slope(), 1e-9);
        assertEquals(1, fit.intercept(), 1e-9);
        assertEquals(1, fit.rSquare(), 1e-9);
        assertEquals(4, fit.n());
        assertEquals(11, fit.predict(5), 1e-9);
    }
}
