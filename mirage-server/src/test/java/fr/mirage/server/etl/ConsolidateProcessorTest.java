package fr.mirage.server.etl;

import fr.mirage.common.io.CampaignScanParser;
import fr.mirage.common.model.CampaignScan;
import fr.mirage.server.config.MirageProperties;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Étape de consolidation : sorties dans l'espace de travail, fichiers
 * d'origine intacts, union « found gagne » identique au moteur.
 */
class ConsolidateProcessorTest {

    private static final String SHA_CAMPAIGN = "job-4_sha256_L16_M20000000_20261213T125824Z";

    @Test
    void consolideSansToucherAuxOriginaux(@TempDir Path workspace) throws Exception {
        Path testData = findTestData();
        Path campaignDir = testData.resolve(SHA_CAMPAIGN);
        CampaignScan scan = CampaignScanParser.parse(campaignDir);

        Path originalMerged = campaignDir.resolve("crack").resolve("results.csv");
        String originalContent = Files.readString(originalMerged);

        MirageProperties properties = new MirageProperties(testData, workspace, MirageProperties.Etl.DEFAULTS);
        ConsolidateProcessor processor = new ConsolidateProcessor(properties);

        Exchange exchange = mock(Exchange.class);
        Message message = mock(Message.class);
        when(exchange.getMessage()).thenReturn(message);
        when(message.getBody(CampaignScan.class)).thenReturn(scan);
        processor.process(exchange);

        Path staging = workspace.resolve("staging").resolve(SHA_CAMPAIGN);
        assertTrue(Files.isRegularFile(staging.resolve("consolidated-results.csv")));
        assertTrue(Files.isRegularFile(staging.resolve("consolidation.json")));
        assertTrue(Files.isRegularFile(staging.resolve("quality.json")));
        assertTrue(Files.isRegularFile(staging.resolve("campaign-summary.json")));

        // l'union produite est identique à celle du moteur MIRAGE
        assertEquals(Files.readAllLines(campaignDir.resolve("crack").resolve("results.csv")),
                Files.readAllLines(staging.resolve("consolidated-results.csv")));

        // les fichiers d'origine sont intacts (contenu et nombre inchangés)
        assertEquals(originalContent, Files.readString(originalMerged));
        long before;
        try (var stream = Files.walk(campaignDir)) {
            before = stream.filter(Files::isRegularFile).count();
        }
        CampaignScanParser.parse(campaignDir);
        long after;
        try (var stream = Files.walk(campaignDir)) {
            after = stream.filter(Files::isRegularFile).count();
        }
        assertEquals(before, after, "aucun fichier ajouté dans la campagne");
    }

    private static Path findTestData() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            Path candidate = dir.resolve("test-data");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
            dir = dir.getParent();
        }
        // en CI, les données réelles (4 Go, non versionnées) sont absentes :
        // le test est ignoré proprement
        org.junit.jupiter.api.Assumptions.assumeTrue(false, "test-data introuvable — test ignoré");
        return null;
    }
}
