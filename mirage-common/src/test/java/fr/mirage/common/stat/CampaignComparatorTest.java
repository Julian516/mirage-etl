package fr.mirage.common.stat;

import fr.mirage.common.TestDataPaths;
import fr.mirage.common.io.CampaignScanParser;
import fr.mirage.common.model.CampaignScan;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Comparaison scientifique intercampagnes (sha256 vs argon2id).
 */
class CampaignComparatorTest {

    @Test
    void compareSha256EtArgon2() throws Exception {
        CampaignScan sha = CampaignScanParser.parse(TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN));
        CampaignScan argon2 = CampaignScanParser.parse(TestDataPaths.campaign(TestDataPaths.ARGON2_CAMPAIGN));

        CampaignComparison comparison = CampaignComparator.compare(List.of(sha, argon2));

        assertEquals(2, comparison.campaigns().size());
        assertEquals(9, comparison.metrics().size());

        CampaignComparison.MetricRow foundPct = row(comparison, "foundPct");
        assertEquals(98.028, foundPct.values().get(0), 1e-6);
        assertEquals(50.0, foundPct.values().get(1), 1e-9);

        CampaignComparison.MetricRow secondsPerRow = row(comparison, "secondsPerRow");
        // argon2 coûte ~6,5 millions de fois plus par ligne que sha256
        double ratio = secondsPerRow.values().get(1) / secondsPerRow.values().get(0);
        assertTrue(ratio > 5_000_000, "ratio sha/argon2 : " + ratio);

        CampaignComparison.MetricRow chainLength = row(comparison, "chainLength");
        assertEquals(16, chainLength.values().get(0), 1e-9);
        assertEquals(100, chainLength.values().get(1), 1e-9);

        // le rendu texte est lisible
        String rendered = comparison.render();
        assertTrue(rendered.contains("Cibles retrouvées"));
        assertTrue(rendered.contains("s/ligne"));
    }

    private static CampaignComparison.MetricRow row(CampaignComparison comparison, String metric) {
        return comparison.metrics().stream()
                .filter(row -> row.metric().equals(metric))
                .findFirst()
                .orElseThrow();
    }
}
