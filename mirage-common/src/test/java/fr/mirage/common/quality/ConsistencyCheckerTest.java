package fr.mirage.common.quality;

import fr.mirage.common.TestDataPaths;
import fr.mirage.common.io.CampaignScanParser;
import fr.mirage.common.model.CampaignScan;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contrôles qualité sur les campagnes réelles.
 *
 * <p>Les campagnes de test ont été produites par le moteur MIRAGE
 * (135 contrôles moteur : 134 ok, 1 skip) : la chaîne de contrôle doit
 * confirmer l'ensemble et détecter l'unique incohérence connue
 * ({@code status-report} = COMPLETED vs {@code execution-report.json} =
 * VALIDATED, sévérité WARN).
 */
class ConsistencyCheckerTest {

    @Test
    void campagneSha256Coherente() throws Exception {
        CampaignScan scan = CampaignScanParser.parse(TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN));
        List<CheckIssue> issues = ConsistencyChecker.check(scan);

        long fails = issues.stream().filter(i -> i.severity() == CheckIssue.Severity.FAIL).count();
        assertEquals(0, fails, "aucun échec sur une campagne validée : " + render(issues));

        // incohérence connue : statut du rapport écrit avant la fin de l'étape
        List<CheckIssue> mismatches = issues.stream()
                .filter(i -> i.id().equals("status.report.mismatch"))
                .toList();
        assertEquals(1, mismatches.size(), "l'incohérence status-report/execution-report est détectée");
        assertEquals(CheckIssue.Severity.WARN, mismatches.get(0).severity());

        // le corpus est vérifié par empreinte SHA-256
        assertTrue(issues.stream().anyMatch(i -> i.id().equals("corpus.sha256")
                && i.severity() == CheckIssue.Severity.OK));
    }

    @Test
    void campagneArgon2Coherente() throws Exception {
        CampaignScan scan = CampaignScanParser.parse(TestDataPaths.campaign(TestDataPaths.ARGON2_CAMPAIGN));
        List<CheckIssue> issues = ConsistencyChecker.check(scan);

        long fails = issues.stream().filter(i -> i.severity() == CheckIssue.Severity.FAIL).count();
        assertEquals(0, fails, "aucun échec sur une campagne validée : " + render(issues));

        // configuration Argon2 vérifiée
        assertTrue(issues.stream().anyMatch(i -> i.id().equals("argon2.config")
                && i.severity() == CheckIssue.Severity.OK));
    }

    private static String render(List<CheckIssue> issues) {
        return issues.stream()
                .filter(i -> i.severity() == CheckIssue.Severity.FAIL)
                .map(i -> i.id() + ": " + i.detail())
                .reduce((a, b) -> a + " ; " + b)
                .orElse("");
    }
}
