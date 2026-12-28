package fr.mirage.server.slurm;

import fr.mirage.common.slurm.SlurmJob;
import fr.mirage.server.TestData;
import fr.mirage.server.config.MirageProperties;
import fr.mirage.server.config.SlurmProperties;
import fr.mirage.server.etl.CampaignScanService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Suivi Slurm : artefacts de campagne enrichis par squeue/sacct (simulés
 * par des scripts exécutables).
 */
class SlurmServiceTest {

    private CampaignScanService scanService() {
        return new CampaignScanService(new MirageProperties(
                TestData.testData(), Path.of("/tmp/mirage-test-ws"), MirageProperties.Etl.DEFAULTS));
    }

    private Path writeFakeCommand(Path dir, String name, String output) throws Exception {
        StringBuilder script = new StringBuilder("#!/bin/sh\n");
        for (String line : output.split("\\n")) {
            script.append("echo '").append(line.replace("'", "'\\''")).append("'\n");
        }
        Path path = dir.resolve(name);
        Files.writeString(path, script.toString());
        path.toFile().setExecutable(true);
        return path;
    }

    @Test
    void enrichitLesJobsAvecLEtatEnDirect(@TempDir Path tempDir) throws Exception {
        Path squeue = writeFakeCommand(tempDir, "squeue", "197|COMPLETED");
        Path sacct = writeFakeCommand(tempDir, "sacct",
                "197|COMPLETED|00:01:40|0:0\n199|FAILED|00:00:07|2:0\n200|COMPLETED|00:00:47|0:0");
        SlurmProperties properties = new SlurmProperties(
                true, false, squeue.toString(), sacct.toString(), "sbatch", "", 5);
        SlurmService service = new SlurmService(scanService(), properties);

        SlurmService.SlurmReport report = service.report(TestData.SHA_CAMPAIGN);

        assertTrue(report.live());
        assertEquals(4, report.jobs().size());
        Map<Long, SlurmJob> byId = new java.util.HashMap<>();
        report.jobs().forEach(job -> byId.put(job.jobId(), job));

        SlurmJob gen = byId.get(197L);
        assertTrue(gen.live());
        assertEquals("COMPLETED", gen.state());
        assertEquals(100.0, gen.elapsedSeconds(), 1e-9);
        assertEquals(0, gen.exitCode());

        SlurmJob sortFinal = byId.get(199L);
        assertEquals("FAILED", sortFinal.state());
        assertEquals(2, sortFinal.exitCode());
        assertTrue(sortFinal.primary(), "slurm-sort-id = 199 : la tentative définitive");
        assertFalse(byId.get(198L).primary(), "198 est la première tentative, abandonnée");
    }

    @Test
    void sansSlurmLesEtatsRestentCeuxDesFichiers(@TempDir Path tempDir) throws Exception {
        // commandes inexistantes : le service se replie sur les artefacts de la campagne
        SlurmProperties properties = new SlurmProperties(
                true, false, tempDir.resolve("introuvable").toString(),
                tempDir.resolve("introuvable").toString(), "sbatch", "", 5);
        SlurmService service = new SlurmService(scanService(), properties);

        SlurmService.SlurmReport report = service.report(TestData.SHA_CAMPAIGN);

        assertFalse(report.live());
        assertEquals(4, report.jobs().size());
        assertTrue(report.jobs().stream().noneMatch(SlurmJob::live));
        assertTrue(report.message().contains("états issus des fichiers"), report.message());
    }

    @Test
    void sacctIndisponibleNEmpechePasLEtatDeLaFile(@TempDir Path tempDir) throws Exception {
        // squeue répond, sacct échoue (slurmdbd désactivé) : l'état de la
        // file d'attente doit quand même enrichir les jobs
        Path squeue = writeFakeCommand(tempDir, "squeue", "197|RUNNING");
        SlurmProperties properties = new SlurmProperties(
                true, false, squeue.toString(),
                tempDir.resolve("introuvable").toString(), "sbatch", "", 5);
        SlurmService service = new SlurmService(scanService(), properties);

        SlurmService.SlurmReport report = service.report(TestData.SHA_CAMPAIGN);

        assertTrue(report.live(), report.message());
        assertTrue(report.message().contains("file d'attente"), report.message());
        assertTrue(report.message().contains("slurmdbd"), report.message());
        SlurmJob gen = report.jobs().stream().filter(j -> j.jobId() == 197L).findFirst().orElseThrow();
        assertEquals("RUNNING", gen.state());
    }

    @Test
    void soumissionDesactiveeParDefaut() {
        SlurmProperties properties = new SlurmProperties(
                true, false, "squeue", "sacct", "sbatch", "/tmp/script.sh", 5);
        SlurmService service = new SlurmService(scanService(), properties);

        Exception e = assertThrows(Exception.class,
                () -> service.submit(TestData.SHA_CAMPAIGN, "gen"));
        assertTrue(e.getMessage().contains("désactivée"));
    }

    @Test
    void soumissionRefuseePourEtapeInconnue() {
        SlurmProperties properties = new SlurmProperties(
                true, true, "squeue", "sacct", "sbatch", "/tmp/script.sh", 5);
        SlurmService service = new SlurmService(scanService(), properties);

        assertThrows(IllegalArgumentException.class,
                () -> service.submit(TestData.SHA_CAMPAIGN, "nimporte-quoi"));
    }

    @Test
    void campagneSansJobsSlurm() throws Exception {
        SlurmService service = new SlurmService(scanService(),
                new SlurmProperties(false, false, "squeue", "sacct", "sbatch", "", 5));

        SlurmService.SlurmReport report = service.report("results/job-123");

        assertTrue(report.jobs().isEmpty());
        assertTrue(report.message().contains("Aucun job Slurm"));
    }
}
