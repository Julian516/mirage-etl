package fr.mirage.common.io;

import fr.mirage.common.TestDataPaths;
import fr.mirage.common.etl.CrackResultsMerger;
import fr.mirage.common.model.CampaignScan.CrackResultsSummary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResultsCsvReaderTest {

    private final Path sha = TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN);

    @Test
    void compteLesResultatsDunWorker() throws Exception {
        CrackResultsSummary summary = ResultsCsvReader.summarize(
                sha.resolve("crack").resolve("worker-0").resolve("results.csv"));
        assertEquals(100_000, summary.rows());
        assertEquals(60_532, summary.found());
        assertEquals(39_468, summary.missing());
    }

    @Test
    void compteLesResultatsConsolides() throws Exception {
        CrackResultsSummary summary = ResultsCsvReader.summarize(sha.resolve("crack").resolve("results.csv"));
        assertEquals(100_000, summary.rows());
        assertEquals(98_028, summary.found());
        assertEquals(1_972, summary.missing());
    }

    @Test
    void fusionFoundGagneSurLesSeptWorkers(@TempDir Path tempDir) throws Exception {
        List<Path> workerCsvs = List.of(
                sha.resolve("crack/worker-0/results.csv"),
                sha.resolve("crack/worker-1/results.csv"),
                sha.resolve("crack/worker-2/results.csv"),
                sha.resolve("crack/worker-3/results.csv"),
                sha.resolve("crack/worker-4/results.csv"),
                sha.resolve("crack/worker-5/results.csv"),
                sha.resolve("crack/worker-6/results.csv"));

        Path output = tempDir.resolve("consolidated-results.csv");
        CrackResultsSummary merged = CrackResultsMerger.merge(workerCsvs, output);

        assertEquals(100_000, merged.rows());
        assertEquals(98_028, merged.found(), "union « found gagne » identique au fichier consolidé du moteur");
        assertEquals(1_972, merged.missing());

        // le fichier produit doit être identique à celui du moteur
        List<String> produced = Files.readAllLines(output);
        List<String> reference = Files.readAllLines(sha.resolve("crack").resolve("results.csv"));
        assertEquals(reference, produced, "fichier consolidé identique à celui du moteur MIRAGE");
    }

    @Test
    void fusionSurCasSynthetique(@TempDir Path tempDir) throws Exception {
        Path a = tempDir.resolve("a.csv");
        Path b = tempDir.resolve("b.csv");
        Files.writeString(a, "row,status\n1,found\n2,missing\n3,missing\n");
        Files.writeString(b, "row,status\n1,missing\n2,found\n3,missing\n");

        CrackResultsSummary merged = CrackResultsMerger.merge(List.of(a, b), tempDir.resolve("out.csv"));
        assertEquals(3, merged.rows());
        assertEquals(2, merged.found());
        assertEquals(1, merged.missing());
    }

    @Test
    void fusionDesaligneeEstRefusee(@TempDir Path tempDir) throws Exception {
        // reprise sur erreur : des fichiers de workers désalignés (un worker
        // interrompu) ne doivent pas produire une consolidation fausse
        Path a = tempDir.resolve("a.csv");
        Path b = tempDir.resolve("b.csv");
        Files.writeString(a, "row,status\n1,found\n2,missing\n");
        Files.writeString(b, "row,status\n1,missing\n3,found\n");

        java.io.IOException e = org.junit.jupiter.api.Assertions.assertThrows(
                java.io.IOException.class,
                () -> CrackResultsMerger.merge(List.of(a, b), tempDir.resolve("out.csv")));
        assertTrue(e.getMessage().contains("désalignées"), e.getMessage());
    }
}
