package fr.mirage.server.etl;

import fr.mirage.server.TestData;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Résolution des campagnes : identifiants inconnus, traversée de chemin,
 * campagnes sous campaigns/.
 */
class CampaignScanServiceTest {

    private CampaignScanService service() {
        return new CampaignScanService(new fr.mirage.server.config.MirageProperties(
                TestData.testData(), Path.of("/tmp/mirage-test-ws"),
                fr.mirage.server.config.MirageProperties.Etl.DEFAULTS));
    }

    @Test
    void refuseLesIdentifiantsInconnus() {
        CampaignScanService service = service();
        assertTrue(service.resolveCampaignDir("campagne-inexistante").isEmpty());
        IOException e = assertThrows(IOException.class, () -> service.scan("campagne-inexistante"));
        assertTrue(e.getMessage().contains("Campagne inconnue"));
    }

    @Test
    void bloqueLaTraverseeDeChemin() {
        CampaignScanService service = service();
        assertTrue(service.resolveCampaignDir("..").isEmpty());
        assertTrue(service.resolveCampaignDir("../..").isEmpty());
        assertTrue(service.resolveCampaignDir("results/../../etc").isEmpty());
    }

    @Test
    void resoutLesCampagnesNichees() {
        CampaignScanService service = service();
        assertTrue(service.resolveCampaignDir("results/job-151").isPresent());
    }

    @Test
    void listeLesCampagnes() throws IOException {
        List<Path> campaigns = service().listCampaigns();
        assertTrue(campaigns.stream().anyMatch(p -> p.getFileName().toString().equals(TestData.SHA_CAMPAIGN)));
        assertTrue(campaigns.stream().anyMatch(p -> p.getFileName().toString().equals(TestData.ARGON2_CAMPAIGN)));
    }
}
