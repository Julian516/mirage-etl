package fr.mirage.server.orchestration;

import fr.mirage.common.etl.CampaignLocator;
import fr.mirage.common.io.CampaignMetadataReader;
import fr.mirage.common.model.CampaignMetadata;
import fr.mirage.server.config.MirageProperties;
import fr.mirage.server.config.OrchestrationProperties;
import fr.mirage.server.etl.CampaignScanService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pilotage en mode simulation : mêmes sorties que les scripts du cluster
 * (campagne, metadata.json, charset, statuts, slurm-{etape}-id), sans Slurm.
 */
class OrchestrationServiceTest {

    private OrchestrationService service(Path resultsRoot) {
        CampaignScanService scanService = new CampaignScanService(
                new MirageProperties(resultsRoot, Path.of("/tmp/mirage-test-ws"), MirageProperties.Etl.DEFAULTS));
        OrchestrationProperties properties = new OrchestrationProperties(
                "simulation", "", "", "", 5120, "00:30:00", "compute", "6G", 7, 4, 0, 5, 60, "");
        return new OrchestrationService(scanService, properties);
    }

    private static OrchestrationService.CampaignRequest request() {
        return new OrchestrationService.CampaignRequest(
                "rcng-extended", "sha256", "loweralpha", 5, 5, 0, 100, 700L, 4, 7, null);
    }

    @Test
    void laGenerationCreeLaCampagneComplete(@TempDir Path resultsRoot) throws Exception {
        OrchestrationService service = service(resultsRoot);

        OrchestrationService.StepResult result = service.generate(request());

        assertTrue(result.simulated());
        assertTrue(result.campaignId().startsWith("job-1_sha256_L100_M700_"), result.campaignId());
        assertEquals(90_001L, result.jobId());

        Path dir = resultsRoot.resolve("campaigns").resolve(result.campaignId());
        assertTrue(Files.isDirectory(dir));
        assertEquals(7, Files.list(dir).filter(p -> p.getFileName().toString().startsWith("worker-")).count());
        assertTrue(Files.isRegularFile(dir.resolve("charset.txt")));
        assertEquals("PREPARED", Files.readString(dir.resolve("status")).trim());
        assertEquals("PREPARED", Files.readString(dir.resolve("status-gen")).trim());
        assertEquals("90001", Files.readString(dir.resolve("slurm-gen-id")).trim());

        CampaignMetadata metadata = CampaignMetadataReader.read(dir);
        assertEquals(result.campaignId(), metadata.campaignId());
        assertEquals("sha256", metadata.algorithm());
        assertEquals("loweralpha", metadata.charset());
        assertEquals(5, metadata.plaintextMin());
        assertEquals(100, metadata.chainLength());
        assertEquals(700L, metadata.chainsPerWorker());
        assertEquals(4900L, metadata.totalChains());
        assertEquals(7, metadata.workers());
        // espace : 26^5 = 11 881 376
        assertEquals(11_881_376L, metadata.space());
    }

    @Test
    void lesEtapesSenchainentSansSlurm(@TempDir Path resultsRoot) throws Exception {
        OrchestrationService service = service(resultsRoot);
        String campaignId = service.generate(request()).campaignId();

        OrchestrationService.StepResult sort = service.sort(campaignId, null, "04:00:00");
        assertTrue(sort.simulated());
        assertEquals(90_101L, sort.jobId());
        Path dir = resultsRoot.resolve("campaigns").resolve(campaignId);
        assertEquals("90101", Files.readString(dir.resolve("slurm-sort-id")).trim());
        assertEquals("PREPARED", Files.readString(dir.resolve("status-sort")).trim());

        OrchestrationService.StepResult crack = service.crack(campaignId, "references.txt", 4, "04:00:00");
        assertEquals(90_201L, crack.jobId());

        OrchestrationService.StepResult report = service.report(campaignId);
        assertTrue(report.jobId() == null);
        assertTrue(report.message().contains("check-campaign.py"), report.message());
    }

    @Test
    void laCampagneCreeeEstDecouverteParLeLocator(@TempDir Path resultsRoot) throws Exception {
        OrchestrationService service = service(resultsRoot);
        String campaignId = service.generate(request()).campaignId();

        List<Path> found = CampaignLocator.findCampaigns(resultsRoot, 3);
        assertTrue(found.stream().anyMatch(p -> p.getFileName().toString().equals(campaignId)),
                "la campagne simulée doit apparaître dans la découverte");
    }

    @Test
    void valideLesParametres() {
        OrchestrationService service = service(Path.of("/tmp"));

        assertThrows(IllegalArgumentException.class, () -> service.generate(
                new OrchestrationService.CampaignRequest("rcng-extended", "sha256", "loweralpha", 8, 5, 0, 100, 700L, 4, 7, null)),
                "min > max refusé");
        assertThrows(IllegalArgumentException.class, () -> service.generate(
                new OrchestrationService.CampaignRequest("rcng-extended", "sha256", "loweralpha", 5, 5, 0, 100, 700L, 4, 99, null)),
                "workers au-delà du maximum");
        assertThrows(IllegalArgumentException.class, () -> service.generate(
                new OrchestrationService.CampaignRequest("rcng-extended", "sha 256", "loweralpha", 5, 5, 0, 100, 700L, 4, 7, null)),
                "algorithme invalide");
        assertThrows(IllegalArgumentException.class, () -> service.generate(
                new OrchestrationService.CampaignRequest("autre-outil", "sha256", "loweralpha", 5, 5, 0, 100, 700L, 4, 7, null)),
                "profil inconnu refusé");
    }

    @Test
    void leProfilRainbowEstReconnu(@TempDir Path resultsRoot) throws Exception {
        OrchestrationService service = service(resultsRoot);

        OrchestrationService.StepResult result = service.generate(new OrchestrationService.CampaignRequest(
                "rainbow", "sha256", "loweralpha", 5, 5, 0, 100, 700L, 4, 7, null));

        assertTrue(result.message().contains("rainbow"));
        Path dir = resultsRoot.resolve("campaigns").resolve(result.campaignId());
        assertEquals(fr.mirage.common.profile.CampaignProfile.RAINBOW_RUST,
                fr.mirage.common.profile.ProfileDetector.detect(dir),
                "la campagne simulée du profil rainbow doit être détectée comme rainbow (Rust)");
    }

    @Test
    void lesDerogationsDuDesktopPrennentLeDessus(@TempDir Path resultsRoot) {
        OrchestrationService service = service(resultsRoot);

        // par défaut : simulation, campagnes sous {racine}/campaigns
        assertTrue(service.simulation());
        assertEquals(resultsRoot.resolve("campaigns"), service.campaignsRoot());

        // dérogations appliquées par la fenêtre Connexion du desktop
        service.setOverrides(new OrchestrationService.OrchestrationOverrides(
                "slurm", "/srv/cluster/mirage/scripts", "/srv/cluster/mirage/bin",
                "gpu", "/srv/cluster/results/campaigns-audit"));
        assertFalse(service.simulation());
        assertEquals(Path.of("/srv/cluster/mirage/scripts"),
                Path.of(serviceOverridesScriptsDir(service)));
        assertEquals(Path.of("/srv/cluster/results/campaigns-audit"), service.campaignsRoot());

        // champs vides = retour à la configuration du backend
        service.setOverrides(new OrchestrationService.OrchestrationOverrides("", "", "", "", ""));
        assertTrue(service.simulation());
        assertEquals(resultsRoot.resolve("campaigns"), service.campaignsRoot());
    }

    private static String serviceOverridesScriptsDir(OrchestrationService service) {
        // scriptsDir() est privé : vérifié indirectement via le mode slurm + génération ?
        // on vérifie simplement que les dérogations sont mémorisées
        return service.overrides().scriptsDir();
    }

    @Test
    void rapportInvalidEstUnResultatMetierPasUneErreur(@TempDir Path tempDir) throws Exception {
        // mode slurm + script factice qui rend INVALID (exit 1), comme
        // check-campaign.py quand des vérifications natives échouent
        Path scripts = tempDir.resolve("scripts");
        Files.createDirectories(scripts);
        Path reportScript = scripts.resolve("submit-report.sh");
        Files.writeString(reportScript,
                "#!/bin/sh\necho 'Statut   : INVALID (check-campaign.py exit 1)'\nexit 1\n");
        reportScript.toFile().setExecutable(true);

        Path campaigns = tempDir.resolve("results").resolve("campaigns");
        Path dir = campaigns.resolve("job-9_test");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("metadata.json"),
                "{\"start_chain_rule\":\"rank * chains_per_worker\",\"algorithm\":\"sha256\"}");

        CampaignScanService scanService = new CampaignScanService(new MirageProperties(
                tempDir.resolve("results"), tempDir.resolve("ws"), MirageProperties.Etl.DEFAULTS));
        OrchestrationProperties properties = new OrchestrationProperties(
                "slurm", "", scripts.toString(), "", 5120, "00:30:00", "compute", "6G", 7, 4, 0, 5, 60, "");
        OrchestrationService service = new OrchestrationService(scanService, properties);

        OrchestrationService.StepResult result = service.report("job-9_test");
        assertTrue(result.message().contains("INVALID"), result.message());
        assertTrue(result.message().contains("exit 1"), result.message());
    }

    @Test
    void valideLaLimiteDeTemps() {
        OrchestrationService service = service(Path.of("/tmp"));

        // formats invalides refusés
        assertThrows(IllegalArgumentException.class, () -> service.generate(
                new OrchestrationService.CampaignRequest("rcng-extended", "sha256", "loweralpha",
                        5, 5, 0, 100, 700L, 4, 7, "4 heures")), "format libre refusé");
        assertThrows(IllegalArgumentException.class, () -> service.generate(
                new OrchestrationService.CampaignRequest("rcng-extended", "sha256", "loweralpha",
                        5, 5, 0, 100, 700L, 4, 7, "04:00")), "HH:MM refusé (HH:MM:SS attendu)");
        // plafond 168 h dépassé
        assertThrows(IllegalArgumentException.class, () -> service.generate(
                new OrchestrationService.CampaignRequest("rcng-extended", "sha256", "loweralpha",
                        5, 5, 0, 100, 700L, 4, 7, "7-00:00:01")), "au-delà de 168 h refusé");
    }

    @Test
    void convertitLesLimitesDeTemps() {
        assertEquals(14400, OrchestrationService.timeLimitSeconds("04:00:00"));
        assertEquals(93784, OrchestrationService.timeLimitSeconds("1-02:03:04"));
        assertEquals(3600, OrchestrationService.timeLimitSeconds("01:00:00"));
    }

    @Test
    void leNettoyageNeSupprimeQueLesSortiesDuCrackage(@TempDir Path resultsRoot) throws Exception {
        OrchestrationService service = service(resultsRoot);
        String campaignId = service.generate(request()).campaignId();
        Path dir = resultsRoot.resolve("campaigns").resolve(campaignId);

        // simuler des sorties de crackage (checkpoint, résultats, journaux) + un fichier ailleurs
        Path crack = dir.resolve("crack");
        Files.createDirectories(crack.resolve("worker-0"));
        Files.writeString(crack.resolve("worker-0").resolve("results.csv"), "row,status\n1,found\n");
        Files.writeString(crack.resolve("worker-0").resolve("results.csv.state"), "rt-corpus-v1\n");
        Files.writeString(crack.resolve("worker-0").resolve("rcrack.log"), "trace\n");
        Files.writeString(crack.resolve("results.csv"), "row,status\n");
        Files.writeString(dir.resolve("metadata.json.annexe"), "à conserver");

        List<String> deleted = service.clean(campaignId);

        assertTrue(deleted.stream().anyMatch(f -> f.contains("crack/worker-0/results.csv")), deleted.toString());
        assertTrue(deleted.stream().anyMatch(f -> f.contains("results.csv.state")), deleted.toString());
        assertTrue(deleted.stream().anyMatch(f -> f.contains("rcrack.log")), deleted.toString());
        assertTrue(Files.isRegularFile(dir.resolve("metadata.json.annexe")), "hors de crack/ : intact");
        assertTrue(Files.isRegularFile(dir.resolve("metadata.json")), "metadata.json intact");
        assertTrue(Files.isDirectory(crack), "le dossier crack/ est conservé");
        assertFalse(Files.isRegularFile(crack.resolve("worker-0").resolve("results.csv")));
    }

    @Test
    void leNettoyageSansSortiesRepondProprement(@TempDir Path resultsRoot) throws Exception {
        OrchestrationService service = service(resultsRoot);
        String campaignId = service.generate(request()).campaignId();
        assertTrue(service.clean(campaignId).isEmpty());
    }

    @Test
    void numeroteLesCampagnesSansCollision(@TempDir Path root) throws Exception {
        assertEquals(1, OrchestrationService.nextCampaignNumber(root));
        Files.createDirectory(root.resolve("job-3_sha256_L16_M20000000_20261213T125824Z"));
        Files.createDirectory(root.resolve("job-17_argon2idm256t6p1_L100_M700_20261213T134535Z"));
        Files.createDirectory(root.resolve("autre-dossier"));
        assertEquals(18, OrchestrationService.nextCampaignNumber(root));
        assertEquals(0, OrchestrationService.campaignNumber("sans-numero"));
        assertEquals(42, OrchestrationService.campaignNumber("job-42_sha256_L16_M20000000_20261213T125824Z"));
    }

    @Test
    void calculesLEspaceEtudie() {
        assertEquals(26L * 26 * 26 * 26 * 26, OrchestrationService.space("loweralpha", 5, 5));
        assertEquals(0, OrchestrationService.space("inconnu-xyz", 5, 5));
        assertEquals(Long.MAX_VALUE, OrchestrationService.space("loweralpha", 28, 28),
                "26^28 dépasse les bornes : plafonné");
    }
}
