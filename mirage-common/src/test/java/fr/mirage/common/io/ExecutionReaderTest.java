package fr.mirage.common.io;

import fr.mirage.common.TestDataPaths;
import fr.mirage.common.model.ExecutionRecord;
import fr.mirage.common.model.StepStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExecutionReaderTest {

    private final Path sha = TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN);

    @Test
    void litLesQuatreEtapes() throws Exception {
        for (String step : ExecutionReader.STEPS) {
            ExecutionRecord record = ExecutionReader.read(sha, step);
            assertNotNull(record, "execution-" + step + ".json");
            assertNotNull(record.startedUtc());
            assertEquals(0, record.exitCode());
        }
    }

    @Test
    void valeursDeLEtapeGen() throws Exception {
        ExecutionRecord gen = ExecutionReader.read(sha, "gen");
        assertEquals(StepStatus.COMPLETED, gen.stepStatus());
        assertEquals(99.693901, gen.elapsedSeconds(), 1e-6);
        assertNotNull(gen.finishedUtc());
        assertTrue(gen.finishedUtc().isAfter(gen.startedUtc()));
    }

    @Test
    void letapeReportEstValidee() throws Exception {
        ExecutionRecord report = ExecutionReader.read(sha, "report");
        assertEquals(StepStatus.VALIDATED, report.stepStatus());
    }

    @Test
    void absentSansFichier() throws Exception {
        assertNull(ExecutionReader.read(TestDataPaths.testData().resolve("results").resolve("job-123"), "gen"));
    }
}
