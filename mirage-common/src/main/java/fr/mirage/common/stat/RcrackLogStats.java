package fr.mirage.common.stat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Statistiques cumulées d'un worker pendant le crackage, extraites des
 * journaux {@code crack/worker-N/rcrack.log}.
 *
 * <p>Ces journaux impriment un bloc « statistics » par lot de 512 hachages ;
 * les totaux du moteur (cryptanalyse, marches, fausses alarmes) sont les
 * <em>sommes</em> de ces blocs — vérifié contre le check-report embarqué
 * (ex. sha256 worker-0 : cryptanalyse 10,81 s, 6 145 951 marches,
 * 519 284 fausses alarmes). Le nombre de cibles retrouvées est lu dans le
 * bloc final (« verified recovery », cumulatif).
 */
public record RcrackLogStats(
        String worker,
        double cryptanalysisSeconds,
        long chainWalkSteps,
        long falseAlarms,
        long falseAlarmSteps,
        long found,
        long total,
        long verified) {

    /**
     * Lit les statistiques cumulées de chaque worker d'un répertoire
     * {@code crack/}. Retourne une liste vide si les journaux sont absents
     * (pas de crackage).
     */
    public static List<RcrackLogStats> parse(Path crackDir) throws IOException {
        if (!Files.isDirectory(crackDir)) {
            return List.of();
        }
        List<RcrackLogStats> result = new ArrayList<>();
        List<Path> workerDirs;
        try (Stream<Path> stream = Files.list(crackDir)) {
            workerDirs = stream
                    .filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().startsWith("worker-"))
                    .sorted(Comparator.comparing(path -> {
                        String name = path.getFileName().toString();
                        try {
                            return Integer.parseInt(name.substring("worker-".length()));
                        } catch (NumberFormatException e) {
                            return Integer.MAX_VALUE;
                        }
                    }))
                    .toList();
        }
        for (Path workerDir : workerDirs) {
            Path log = workerDir.resolve("rcrack.log");
            if (!Files.isRegularFile(log)) {
                continue;
            }
            result.add(parseWorkerLog(log, workerDir.getFileName().toString()));
        }
        return result;
    }

    static RcrackLogStats parseWorkerLog(Path log, String worker) throws IOException {
        double cryptanalysis = 0;
        long steps = 0;
        long falseAlarms = 0;
        long falseAlarmSteps = 0;
        long foundSum = 0;
        long verified = -1;
        long total = -1;

        for (String line : Files.readAllLines(log)) {
            String trimmed = line.trim();
            Matcher m = FOUND.matcher(trimmed);
            if (m.matches()) {
                foundSum += Long.parseLong(m.group(1));
                total = Long.parseLong(m.group(2));
                continue;
            }
            m = CRYPTANALYSIS.matcher(trimmed);
            if (m.matches()) {
                cryptanalysis += Double.parseDouble(m.group(1));
                continue;
            }
            m = WALK_STEPS.matcher(trimmed);
            if (m.matches()) {
                steps += Long.parseLong(m.group(1));
                continue;
            }
            m = FALSE_ALARM.matcher(trimmed);
            if (m.matches()) {
                falseAlarms += Long.parseLong(m.group(1));
                continue;
            }
            m = FALSE_ALARM_STEPS.matcher(trimmed);
            if (m.matches()) {
                falseAlarmSteps += Long.parseLong(m.group(1));
                continue;
            }
            m = VERIFIED.matcher(trimmed);
            if (m.matches()) {
                verified = Long.parseLong(m.group(1));
                total = Long.parseLong(m.group(2));
            }
        }
        long found = verified >= 0 ? verified : foundSum;
        return new RcrackLogStats(worker, cryptanalysis, steps, falseAlarms, falseAlarmSteps, found, total, verified);
    }

    private static final Pattern FOUND = Pattern.compile("plaintext found:\\s*(\\d+)\\s+of\\s+(\\d+).*");
    private static final Pattern CRYPTANALYSIS = Pattern.compile("total cryptanalysis time:\\s*([0-9.]+)\\s*s");
    private static final Pattern WALK_STEPS = Pattern.compile("total chain walk step:\\s*(\\d+)");
    private static final Pattern FALSE_ALARM = Pattern.compile("total false alarm:\\s*(\\d+)");
    private static final Pattern FALSE_ALARM_STEPS = Pattern.compile("total chain walk step due to false alarm:\\s*(\\d+)");
    private static final Pattern VERIFIED = Pattern.compile("verified recovery:\\s*(\\d+)\\s+of\\s+(\\d+).*");
}
