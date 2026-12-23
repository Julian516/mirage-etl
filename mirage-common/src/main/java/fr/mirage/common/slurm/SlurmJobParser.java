package fr.mirage.common.slurm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Lecture des artefacts Slurm d'une campagne :
 * <ul>
 *   <li>{@code slurm-{etape}-id} — identifiant du job de l'étape ;</li>
 *   <li>{@code slurm-{etape}-{id}.out} / {@code .err} — sorties du job.</li>
 * </ul>
 *
 * <p>Une étape peut avoir connu plusieurs tentatives (ex. job-4 : deux jobs
 * de tri, 198 puis 199) : tous les identifiants présents sont restitués, le
 * job déclaré par {@code slurm-{etape}-id} étant marqué « primary ».
 */
public final class SlurmJobParser {

    /** Étapes orchestrées par Slurm. */
    public static final List<String> STEPS = List.of("gen", "sort", "crack", "report");

    private static final Pattern OUTPUT_FILE = Pattern.compile("slurm-([a-z]+)-(\\d+)\\.(out|err)");

    private SlurmJobParser() {
    }

    /** Restitue les jobs Slurm enregistrés dans la campagne (triés par étape puis id). */
    public static List<SlurmJob> parse(Path campaignDir) throws IOException {
        List<SlurmJob> jobs = new ArrayList<>();
        for (String step : STEPS) {
            Long primary = readPrimaryId(campaignDir, step);
            Set<Long> ids = new LinkedHashSet<>();
            try (Stream<Path> files = Files.list(campaignDir)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    Matcher matcher = OUTPUT_FILE.matcher(file.getFileName().toString());
                    if (matcher.matches() && matcher.group(1).equals(step)) {
                        ids.add(Long.parseLong(matcher.group(2)));
                    }
                }
            }
            if (primary != null) {
                ids.add(primary);
            }
            for (Long id : ids.stream().sorted().toList()) {
                String out = "slurm-" + step + "-" + id + ".out";
                String err = "slurm-" + step + "-" + id + ".err";
                Path outPath = campaignDir.resolve(out);
                Path errPath = campaignDir.resolve(err);
                jobs.add(SlurmJob.fromFiles(step, id,
                        id.equals(primary),
                        Files.isRegularFile(outPath) ? out : null,
                        Files.isRegularFile(errPath) ? err : null));
            }
        }
        jobs.sort(Comparator.comparingInt((SlurmJob job) -> STEPS.indexOf(job.step()))
                .thenComparing(SlurmJob::jobId));
        return jobs;
    }

    private static Long readPrimaryId(Path campaignDir, String step) throws IOException {
        Path idFile = campaignDir.resolve("slurm-" + step + "-id");
        if (!Files.isRegularFile(idFile)) {
            return null;
        }
        try {
            return Long.parseLong(Files.readString(idFile).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
