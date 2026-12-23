package fr.mirage.common.etl;

import fr.mirage.common.TestDataPaths;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CampaignLocatorTest {

    @Test
    void trouveLesCampagnesReelles() throws Exception {
        List<Path> campaigns = CampaignLocator.findCampaigns(TestDataPaths.testData(), 2);
        List<String> names = campaigns.stream().map(p -> p.getFileName().toString()).toList();

        // les deux campagnes de test + la campagne réelle au format antérieur (job-151) ;
        // le pilotage peut en ajouter d'autres (test-data/campaigns/) : présence exigée, pas de compte exact
        assertTrue(campaigns.size() >= 3, "campagnes : " + names);
        assertTrue(names.contains(TestDataPaths.SHA_CAMPAIGN));
        assertTrue(names.contains(TestDataPaths.ARGON2_CAMPAIGN));
        assertTrue(names.contains("job-151"));
    }

    @Test
    void exclutLesAnciennesDonneesFictives() throws Exception {
        List<Path> campaigns = CampaignLocator.findCampaigns(TestDataPaths.testData(), 2);
        assertFalse(campaigns.stream().anyMatch(p -> p.getFileName().toString().equals("job-123")));
        assertFalse(campaigns.stream().anyMatch(p -> p.getFileName().toString().equals("results")));
    }

    @Test
    void isCampaignReconnaitLesCampagnesReelles() {
        assertTrue(CampaignLocator.isCampaign(TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN)));
        assertTrue(CampaignLocator.isCampaign(TestDataPaths.campaign(TestDataPaths.ARGON2_CAMPAIGN)));
        assertTrue(CampaignLocator.isCampaign(TestDataPaths.testData().resolve("results").resolve("job-151")),
                "campagne réelle au format antérieur");
        assertFalse(CampaignLocator.isCampaign(TestDataPaths.testData().resolve("results").resolve("job-123")));
    }

    @Test
    void racineAbsenteSansErreur() throws Exception {
        assertTrue(CampaignLocator.findCampaigns(Path.of("/nulle/part"), 2).isEmpty());
    }
}
