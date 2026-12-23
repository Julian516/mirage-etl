package fr.mirage.common.io;

import fr.mirage.common.TestDataPaths;
import fr.mirage.common.model.Argon2TableConfig;
import fr.mirage.common.model.CrackCheckpoint;
import fr.mirage.common.model.TableParams;
import fr.mirage.common.model.TableSeal;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lecture des fichiers annexes des tables : .params, .integrity, .argon2,
 * results.csv.state.
 */
class TableArtifactsReaderTest {

    private final Path sha = TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN);
    private final Path argon2 = TestDataPaths.campaign(TestDataPaths.ARGON2_CAMPAIGN);

    @Test
    void litLesParamsDeTable() throws Exception {
        TableParams params = TableParamsReader.read(
                sha.resolve("worker-0/sha256_mirage-ab#28-28_0_16x20000000_0.start0.rt.params"));
        assertEquals("rcng-params-v1", params.magic());
        assertEquals(0, params.start());
        assertNotNull(params.charsetFingerprint());
        assertEquals(64, params.charsetFingerprint().length());
    }

    @Test
    void litLeScellementDeTable() throws Exception {
        TableSeal seal = TableSealReader.read(
                sha.resolve("worker-0/sha256_mirage-ab#28-28_0_16x20000000_0.start0.rt.integrity"));
        assertEquals("rt-seal-v2", seal.magic());
        assertNotNull(seal.sealHash());
        assertEquals(64, seal.sealHash().length());
        assertEquals("sha256_mirage-ab#28-28_0_16x20000000", seal.descriptor());
        assertEquals(64, seal.charsetFingerprint().length());
        assertEquals(2, seal.proofs().size());
    }

    @Test
    void litLaConfigurationArgon2() throws Exception {
        Argon2TableConfig config = Argon2ConfigReader.read(
                argon2.resolve("worker-0/argon2idm256t6p1_loweralpha#5-5_0_100x700_0.start0.rt.argon2"));
        assertEquals("argon2idm256t6p1", config.algorithm());
        assertEquals(262144, config.mKib());
        assertEquals(6, config.t());
        assertEquals(1, config.p());
        assertEquals(19, config.version());
        assertEquals("MIRAGE-TEST-0001", config.salt());
        assertEquals(32, config.digestBytes());
    }

    @Test
    void litLeCheckpointDuCrackage() throws Exception {
        CrackCheckpoint checkpoint = CheckpointReader.read(
                sha.resolve("crack/worker-0/results.csv.state"));
        assertEquals("rt-corpus-v1", checkpoint.magic());
        assertNotNull(checkpoint.corpusSha256());
        assertEquals(64, checkpoint.corpusSha256().length());
        assertEquals(4, checkpoint.counters().size());
        assertEquals(100_000, checkpoint.counters().get(1), "le 2e compteur reflète les lignes traitées");
        assertEquals(2, checkpoint.proofs().size());
        assertTrue(checkpoint.proofs().stream().allMatch(p -> p.matches("[0-9a-f]{64}")));
    }
}
