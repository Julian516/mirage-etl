package fr.mirage.server.slurm;

import fr.mirage.common.slurm.SacctOutputParser;
import fr.mirage.common.slurm.SlurmJob;
import fr.mirage.common.slurm.SlurmJobParser;
import fr.mirage.common.slurm.SqueueOutputParser;
import fr.mirage.server.config.SlurmProperties;
import fr.mirage.server.etl.CampaignScanService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Suivi et pilotage Slurm des campagnes.
 *
 * <p>Lecture : artefacts enregistrés dans la campagne
 * ({@code slurm-{etape}-id}, {@code slurm-*.out/.err}) enrichis, quand le
 * cluster est joignable, par l'état en direct de {@code squeue}/{@code sacct}.
 * En l'absence de Slurm (poste de développement), les états restent ceux
 * des fichiers.
 *
 * <p>Pilotage : la soumission ({@code sbatch}) est désactivée par défaut —
 * voir {@link SlurmProperties}.
 */
@Service
public class SlurmService {

    private static final Logger log = LoggerFactory.getLogger(SlurmService.class);

    private static final Set<String> STEPS = Set.of("gen", "sort", "crack", "report");

    private final CampaignScanService scanService;
    private final SlurmProperties properties;

    public SlurmService(CampaignScanService scanService, SlurmProperties properties) {
        this.scanService = scanService;
        this.properties = properties;
    }

    /** Rapport Slurm complet d'une campagne (jobs, état en direct, message). */
    public record SlurmReport(List<SlurmJob> jobs, boolean live, String message) {
    }

    public SlurmReport report(String campaignId) throws IOException {
        Path dir = scanService.resolveCampaignDir(campaignId)
                .orElseThrow(() -> new IOException("Campagne inconnue : " + campaignId));
        List<SlurmJob> jobs = SlurmJobParser.parse(dir);
        if (jobs.isEmpty()) {
            return new SlurmReport(jobs, false, "Aucun job Slurm enregistré dans cette campagne");
        }
        if (!properties.enabled()) {
            return new SlurmReport(jobs, false, "Interrogation Slurm désactivée — états issus des fichiers de campagne");
        }
        // squeue et sacct sont interrogés SÉPARÉMENT : la comptabilité
        // (sacct) peut être désactivée (slurmdbd absent) sans priver la
        // file d'attente (squeue) de son enrichissement.
        Map<Long, String> queue = Map.of();
        String queueMessage = "";
        try {
            queue = SqueueOutputParser.parse(runSqueue(jobs));
        } catch (IOException e) {
            log.info("squeue indisponible pour {} : {}", campaignId, e.getMessage());
        }
        Map<Long, SacctOutputParser.SacctEntry> accounting = Map.of();
        String accountingMessage = "";
        try {
            accounting = SacctOutputParser.parse(runSacct(jobs));
        } catch (IOException e) {
            accountingMessage = "comptabilité Slurm (slurmdbd) indisponible";
            log.info("sacct indisponible pour {} : {}", campaignId, e.getMessage());
        }

        List<SlurmJob> enriched = new ArrayList<>(jobs.size());
        for (SlurmJob job : jobs) {
            String state = queue.get(job.jobId());
            SacctOutputParser.SacctEntry entry = accounting.get(job.jobId());
            if (entry != null) {
                enriched.add(job.withLiveState(
                        state != null ? state : entry.state(),
                        entry.elapsedSeconds(),
                        entry.exitCode()));
            } else if (state != null) {
                enriched.add(job.withLiveState(state, null, null));
            } else {
                enriched.add(job);
            }
        }
        boolean live = !queue.isEmpty() || !accounting.isEmpty();
        StringBuilder message = new StringBuilder();
        if (live) {
            message.append("États Slurm relevés en direct");
            if (queue.isEmpty() && !accounting.isEmpty()) {
                message.append(" (comptabilité)");
            } else if (!queue.isEmpty() && accounting.isEmpty()) {
                message.append(" (file d'attente)");
            }
            if (!accountingMessage.isEmpty()) {
                message.append(" ; ").append(accountingMessage);
            }
        } else if (!accountingMessage.isEmpty()) {
            message.append(accountingMessage).append(" — états issus des fichiers de campagne");
        } else {
            message.append("Slurm joignable mais jobs hors file et sans comptabilité — états issus des fichiers");
        }
        return new SlurmReport(enriched, live, message.toString());
    }

    /**
     * Soumet une nouvelle étape de la campagne (sécurité : désactivé par
     * défaut, script de soumission obligatoire).
     */
    public long submit(String campaignId, String step) throws IOException {
        if (!properties.submitEnabled()) {
            throw new IOException("Soumission Slurm désactivée (mirage.slurm.submit-enabled=false)");
        }
        if (!STEPS.contains(step)) {
            throw new IllegalArgumentException("Étape inconnue : " + step + " (attendu : " + STEPS + ")");
        }
        if (properties.submitScript().isBlank()) {
            throw new IOException("Aucun script de soumission configuré (mirage.slurm.submit-script)");
        }
        Path dir = scanService.resolveCampaignDir(campaignId)
                .orElseThrow(() -> new IOException("Campagne inconnue : " + campaignId));
        String output = run(List.of(properties.sbatchCommand(), "--parsable",
                "-D", dir.toString(), properties.submitScript(), step, campaignId));
        String first = output.lines().map(String::trim).filter(line -> !line.isEmpty()).findFirst()
                .orElseThrow(() -> new IOException("sbatch n'a pas retourné d'identifiant de job : " + output));
        try {
            return Long.parseLong(first);
        } catch (NumberFormatException e) {
            throw new IOException("Identifiant de job illisible dans la sortie de sbatch : " + first);
        }
    }

    private String runSqueue(List<SlurmJob> jobs) throws IOException {
        return run(List.of(properties.squeueCommand(), "-h", "-j", ids(jobs), "-o", "%i|%T"));
    }

    private String runSacct(List<SlurmJob> jobs) throws IOException {
        return run(List.of(properties.sacctCommand(), "-n", "-P",
                "-o", "JobID,State,Elapsed,ExitCode", "-j", ids(jobs)));
    }

    private static String ids(List<SlurmJob> jobs) {
        return jobs.stream().map(job -> Long.toString(job.jobId())).collect(Collectors.joining(","));
    }

    /** Exécute une commande avec délai maximal et restitue sa sortie. */
    private String run(List<String> command) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        // locale explicite : évite les avertissements LC_ALL des commandes Slurm
        builder.environment().put("LC_ALL", "C");
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new IOException("commande introuvable : " + command.get(0));
        }
        byte[] buffer;
        try {
            boolean finished = process.waitFor(properties.timeoutSeconds(), TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IOException("délai dépassé (" + properties.timeoutSeconds() + " s) : " + command.get(0));
            }
            try (var in = process.getInputStream()) {
                buffer = in.readAllBytes();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("interrompu : " + command.get(0));
        }
        if (process.exitValue() != 0) {
            throw new IOException(command.get(0) + " a échoué (code " + process.exitValue() + ") : "
                    + new String(buffer, StandardCharsets.UTF_8).strip());
        }
        return new String(buffer, StandardCharsets.UTF_8);
    }
}
