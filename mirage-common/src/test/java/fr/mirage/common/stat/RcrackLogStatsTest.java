package fr.mirage.common.stat;

import fr.mirage.common.TestDataPaths;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Analyse du journal fusionné crack/rcrack.log des campagnes réelles.
 */
class RcrackLogStatsTest {

    @Test
    void extraitLesStatistiquesSha256() throws Exception {
        List<RcrackLogStats> workers = RcrackLogStats.parse(
                TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN).resolve("crack"));

        assertEquals(7, workers.size());
        RcrackLogStats worker0 = workers.get(0);
        assertEquals("worker-0", worker0.worker());
        assertEquals(100000, worker0.total());
        assertEquals(60532, worker0.found());
        assertEquals(60532, worker0.verified());
        assertEquals(519284, worker0.falseAlarms());
        assertEquals(6145951, worker0.chainWalkSteps());
        // somme des marches dues aux fausses alarmes (cohérente avec metrics.json : false_alarm_hashes)
        assertEquals(3400844, worker0.falseAlarmSteps());
        assertTrue(worker0.cryptanalysisSeconds() > 10.5 && worker0.cryptanalysisSeconds() < 11.0,
                "cryptanalyse ≈ 10,81 s : " + worker0.cryptanalysisSeconds());
    }

    @Test
    void extraitLesStatistiquesArgon2() throws Exception {
        List<RcrackLogStats> workers = RcrackLogStats.parse(
                TestDataPaths.campaign(TestDataPaths.ARGON2_CAMPAIGN).resolve("crack"));

        assertEquals(7, workers.size());
        RcrackLogStats worker0 = workers.get(0);
        assertEquals(16, worker0.total());
        assertEquals(1, worker0.found());
        assertEquals(3, worker0.falseAlarms());
        assertEquals(74305, worker0.chainWalkSteps());
        assertEquals(124, worker0.falseAlarmSteps());
        assertTrue(worker0.cryptanalysisSeconds() > 81000 && worker0.cryptanalysisSeconds() < 82000,
                "cryptanalyse ≈ 81 739 s : " + worker0.cryptanalysisSeconds());
    }

    @Test
    void journalAbsentSansErreur() throws Exception {
        assertTrue(RcrackLogStats.parse(
                TestDataPaths.testData().resolve("results").resolve("job-151")).isEmpty());
    }
}
