package fr.mirage.common.io;

import fr.mirage.common.TestDataPaths;
import fr.mirage.common.model.CampaignMetadata;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lecture de metadata.json sur les deux campagnes réelles.
 */
class CampaignMetadataReaderTest {

    @Test
    void litLesMetadonneesSha256() throws Exception {
        CampaignMetadata metadata = CampaignMetadataReader.read(TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN));

        assertEquals(TestDataPaths.SHA_CAMPAIGN, metadata.campaignId());
        assertEquals("sha256", metadata.algorithm());
        assertEquals("mirage-ab", metadata.charset());
        assertEquals(28, metadata.plaintextMin());
        assertEquals(28, metadata.plaintextMax());
        assertEquals(268435456L, metadata.space());
        assertEquals(16, metadata.chainLength());
        assertEquals(20_000_000L, metadata.chainsPerWorker());
        assertEquals(140_000_000L, metadata.totalChains());
        assertEquals(7, metadata.workers());
        assertEquals("rank * chains_per_worker", metadata.startChainRule());
        assertEquals("distributed-per-table", metadata.crackMode());
        assertTrue(metadata.coverage());
        assertEquals(5120L, metadata.memoryLimitMib());

        assertEquals(100000L, metadata.corpus().rows());
        assertEquals("references.txt", metadata.corpus().path());
        assertNotNull(metadata.corpus().sha256());
        assertEquals(64, metadata.corpus().sha256().length());

        assertNotNull(metadata.binariesSha256().rtgenSha256());
        assertNotNull(metadata.binariesSha256().rtsortSha256());
        assertNotNull(metadata.binariesSha256().rcrackSha256());
        assertNotNull(metadata.binariesSha256().rtdumpSha256());
        // pas de commit git enregistré sur cette campagne
        assertNull(metadata.engine().gitCommit());
    }

    @Test
    void litLesMetadonneesArgon2() throws Exception {
        CampaignMetadata metadata = CampaignMetadataReader.read(TestDataPaths.campaign(TestDataPaths.ARGON2_CAMPAIGN));

        assertEquals("argon2idm256t6p1", metadata.algorithm());
        assertEquals("loweralpha", metadata.charset());
        assertEquals(5, metadata.plaintextMin());
        assertEquals(100, metadata.chainLength());
        assertEquals(700L, metadata.chainsPerWorker());
        assertEquals(4900L, metadata.totalChains());
        assertEquals(16L, metadata.corpus().rows());
    }

    @Test
    void absenteSansFichier() throws Exception {
        assertTrue(CampaignMetadataReader.readIfPresent(
                TestDataPaths.testData().resolve("results").resolve("job-123")).isPresent());
        assertTrue(CampaignMetadataReader.readIfPresent(
                TestDataPaths.testData().resolve("results").resolve("job-124")).isEmpty());
    }
}
