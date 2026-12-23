package fr.mirage.common.slurm;

import fr.mirage.common.TestDataPaths;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lecture des artefacts Slurm des campagnes réelles.
 */
class SlurmJobParserTest {

    @Test
    void litLesJobsDeLaCampagneSha256() throws Exception {
        List<SlurmJob> jobs = SlurmJobParser.parse(TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN));

        // gen 197, sort 198 puis 199 (nouvelle tentative), crack 200 ; pas de report
        assertEquals(4, jobs.size());
        assertEquals(List.of(197L, 198L, 199L, 200L), jobs.stream().map(SlurmJob::jobId).toList());

        SlurmJob gen = jobs.get(0);
        assertEquals("gen", gen.step());
        assertTrue(gen.primary(), "slurm-gen-id = 197");
        assertEquals("slurm-gen-197.out", gen.outFile());
        assertEquals("slurm-gen-197.err", gen.errFile());
        assertFalse(gen.live());

        SlurmJob sortRetry = jobs.get(1);
        assertEquals("sort", sortRetry.step());
        assertFalse(sortRetry.primary(), "198 est une tentative antérieure (slurm-sort-id = 199)");

        SlurmJob sortFinal = jobs.get(2);
        assertTrue(sortFinal.primary());
        assertNull(jobs.get(3).state(), "pas d'état sans interrogation du cluster");
    }

    @Test
    void litLesJobsDeLaCampagneArgon2() throws Exception {
        List<SlurmJob> jobs = SlurmJobParser.parse(TestDataPaths.campaign(TestDataPaths.ARGON2_CAMPAIGN));

        assertEquals(3, jobs.size());
        assertEquals(List.of("gen", "sort", "crack"), jobs.stream().map(SlurmJob::step).toList());
        assertEquals(List.of(215L, 251L, 252L), jobs.stream().map(SlurmJob::jobId).toList());
        assertTrue(jobs.stream().allMatch(SlurmJob::primary));
        for (SlurmJob job : jobs) {
            assertNotNull(job.outFile());
            assertNotNull(job.errFile());
        }
    }

    @Test
    void campagneSansSlurm() throws Exception {
        assertTrue(SlurmJobParser.parse(TestDataPaths.testData().resolve("results").resolve("job-123")).isEmpty());
    }
}
