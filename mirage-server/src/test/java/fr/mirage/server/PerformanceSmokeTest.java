package fr.mirage.server;

import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.stat.CampaignStatistics;
import fr.mirage.server.config.MirageProperties;
import fr.mirage.server.etl.CampaignScanService;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fumée de performance : bornes volontairement larges, simples garde-fous
 * contre les régressions accidentelles (fusion en flux, pas de chargement
 * complet des 700 000 lignes en mémoire).
 */
class PerformanceSmokeTest {

    private CampaignScanService service() {
        return new CampaignScanService(new MirageProperties(
                TestData.testData(), Path.of("/tmp/mirage-test-ws"), MirageProperties.Etl.DEFAULTS));
    }

    @Test
    void lectureCompleteDeJob4EnTempsRaisonnable() throws Exception {
        long start = System.currentTimeMillis();
        CampaignScan scan = service().scan(TestData.SHA_CAMPAIGN);
        long elapsed = System.currentTimeMillis() - start;

        assertEquals(7, scan.workers().size());
        assertEquals(100_000, scan.crack().merged().rows());
        assertTrue(elapsed < 60_000, "lecture complète de job-4 en " + elapsed + " ms (bornes : 60 s)");
    }

    @Test
    void analyseScientifiqueEnTempsRaisonnable() throws Exception {
        CampaignScan scan = service().scan(TestData.SHA_CAMPAIGN);

        long start = System.currentTimeMillis();
        CampaignStatistics statistics = CampaignStatistics.analyze(scan);
        long elapsed = System.currentTimeMillis() - start;

        assertEquals(7, statistics.crackLog().size());
        assertTrue(statistics.effectiveSpace().summary().n() == 7);
        assertTrue(elapsed < 30_000, "analyse scientifique de job-4 en " + elapsed + " ms (bornes : 30 s)");
    }
}
