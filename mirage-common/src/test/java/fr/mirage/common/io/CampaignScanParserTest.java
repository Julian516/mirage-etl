package fr.mirage.common.io;

import fr.mirage.common.TestDataPaths;
import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.profile.CampaignProfile;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lecture agrégée complète d'une campagne.
 */
class CampaignScanParserTest {

    @Test
    void parseLaCampagneSha256() throws Exception {
        Path dir = TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN);
        CampaignScan scan = CampaignScanParser.parse(dir);

        assertEquals(TestDataPaths.SHA_CAMPAIGN, scan.campaignId());
        assertEquals(CampaignProfile.RCNG_EXTENDED, scan.profile());

        // 4 exécutions, 5 statuts (campagne + 4 étapes)
        assertEquals(4, scan.executions().size());
        assertEquals(5, scan.stepStatuses().size());

        // 7 workers, chacun avec table + scellement + télémétrie + résultats
        assertEquals(7, scan.workers().size());
        for (CampaignScan.WorkerRun worker : scan.workers()) {
            assertNotNull(worker.table(), worker.name());
            assertNotNull(worker.params());
            assertNotNull(worker.seal());
            assertNotNull(worker.genMetrics());
            assertNotNull(worker.sortMetrics());
            assertNotNull(worker.crackMetrics());
            assertNotNull(worker.crackResults());
            assertEquals(100_000, worker.crackResults().rows());
        }
        // règle de départ : worker-6 commence à 120 000 000
        assertEquals(120_000_000L, scan.workers().get(6).params().start());

        // consolidation : 7 workers, règle found-wins, 98 028 trouvés
        assertNotNull(scan.crack());
        assertEquals(7, scan.crack().byWorker().size());
        assertEquals("found-wins", scan.crack().mergeRule());
        assertEquals(98_028, scan.crack().merged().found());

        // rapports présents
        assertNotNull(scan.report());
        assertEquals(98_028L, scan.report().aggregates().targetsFound());
        assertNotNull(scan.checkReport());
        assertEquals(135, scan.checkReport().summary().total());

        // volume réel (tables + bitmaps ≈ 2,6 Go)
        assertTrue(scan.totalBytes() > 2_000_000_000L, "volume = " + scan.totalBytes());
    }

    @Test
    void parseLaCampagneArgon2() throws Exception {
        CampaignScan scan = CampaignScanParser.parse(TestDataPaths.campaign(TestDataPaths.ARGON2_CAMPAIGN));

        assertEquals(7, scan.workers().size());
        for (CampaignScan.WorkerRun worker : scan.workers()) {
            assertNotNull(worker.argon2(), worker.name() + " doit porter sa configuration Argon2");
            assertEquals(700L, worker.table().chains());
        }
        assertEquals(16, scan.crack().merged().rows());
        assertEquals(8, scan.crack().merged().found());
        assertEquals(8, scan.crack().merged().missing());
    }

    @Test
    void lesFichiersOriginauxRestentIntacts() throws Exception {
        Path dir = TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN);
        Path reference = dir.resolve("crack").resolve("results.csv");
        String before = java.nio.file.Files.readString(reference);

        CampaignScanParser.parse(dir);

        assertEquals(before, java.nio.file.Files.readString(reference),
                "la lecture ne doit jamais modifier les fichiers d'origine");
    }
}
