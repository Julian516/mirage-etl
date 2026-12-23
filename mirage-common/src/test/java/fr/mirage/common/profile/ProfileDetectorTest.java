package fr.mirage.common.profile;

import fr.mirage.common.TestDataPaths;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProfileDetectorTest {

    @Test
    void detecteLeProfilRcngSha256() {
        assertEquals(CampaignProfile.RCNG_EXTENDED,
                ProfileDetector.detect(TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN)));
    }

    @Test
    void detecteLeProfilRcngArgon2() {
        assertEquals(CampaignProfile.RCNG_EXTENDED,
                ProfileDetector.detect(TestDataPaths.campaign(TestDataPaths.ARGON2_CAMPAIGN)));
    }

    @Test
    void detecteLeProfilRcngAuFormatAnterieur() {
        // job-151 : metadata au schéma de décembre (start_chain_rule, pas de binaries_sha256)
        assertEquals(CampaignProfile.RCNG_EXTENDED,
                ProfileDetector.detect(TestDataPaths.testData().resolve("results").resolve("job-151")));
    }

    @Test
    void ancienneDonneeFictiveNonReconnue() {
        // l'ancien format ({"algorithm":...,"workers":...}) n'est pas un profil producteur
        assertEquals(CampaignProfile.UNKNOWN,
                ProfileDetector.detect(TestDataPaths.testData().resolve("results").resolve("job-123")));
    }

    @Test
    void repertoireSansMetadataInconnu() {
        assertEquals(CampaignProfile.UNKNOWN,
                ProfileDetector.detect(TestDataPaths.testData().resolve("results").resolve("job-124")));
    }
}
