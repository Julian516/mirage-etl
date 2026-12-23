package fr.mirage.common.io;

import fr.mirage.common.etl.CrackResultsMerger;
import fr.mirage.common.model.Argon2TableConfig;
import fr.mirage.common.model.CampaignMetadata;
import fr.mirage.common.model.CampaignReport;
import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.model.CampaignScan.CrackConsolidation;
import fr.mirage.common.model.CampaignScan.CrackResultsSummary;
import fr.mirage.common.model.CampaignScan.WorkerRun;
import fr.mirage.common.model.CheckReport;
import fr.mirage.common.model.ExecutionRecord;
import fr.mirage.common.model.RtTableFile;
import fr.mirage.common.model.RunMetrics;
import fr.mirage.common.model.StepStatus;
import fr.mirage.common.model.TableParams;
import fr.mirage.common.model.TableSeal;
import fr.mirage.common.profile.CampaignProfile;
import fr.mirage.common.profile.ProfileDetector;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Lecture complète d'une campagne : agrège tous les artefacts décrits dans le
 * catalogue des données en un {@link CampaignScan} unique.
 *
 * <p>Lecture seule : les fichiers originaux ne sont jamais modifiés.
 */
public final class CampaignScanParser {

    private CampaignScanParser() {
    }

    public static CampaignScan parse(Path campaignDir) throws IOException {
        Path dir = campaignDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            throw new IOException("Répertoire de campagne introuvable : " + dir);
        }
        String campaignId = dir.getFileName().toString();
        CampaignProfile profile = ProfileDetector.detect(dir);
        CampaignMetadata metadata = CampaignMetadataReader.readIfPresent(dir).orElse(null);

        Map<String, ExecutionRecord> executions = new LinkedHashMap<>();
        for (String step : ExecutionReader.STEPS) {
            ExecutionRecord record = ExecutionReader.read(dir, step);
            if (record != null) {
                executions.put(step, record);
            }
        }

        Map<String, StepStatus> statuses = new LinkedHashMap<>();
        StatusReader.read(dir, "").ifPresent(status -> statuses.put("campaign", status));
        for (String step : ExecutionReader.STEPS) {
            StatusReader.read(dir, step).ifPresent(status -> statuses.put(step, status));
        }

        List<WorkerRun> workers = new ArrayList<>();
        List<Path> workerDirs = listWorkerDirs(dir);
        for (Path workerDir : workerDirs) {
            workers.add(parseWorker(dir, workerDir));
        }

        CrackConsolidation consolidation = parseCrackConsolidation(dir, workerDirs);

        CampaignReport report = ReportReader.readCampaignReport(dir).orElse(null);
        CheckReport checkReport = ReportReader.readCheckReport(dir).orElse(null);

        long totalBytes = totalSize(dir);

        return new CampaignScan(campaignId, dir, profile, metadata, executions, statuses,
                List.copyOf(workers), consolidation, report, checkReport, List.of(), totalBytes,
                OffsetDateTime.now());
    }

    private static List<Path> listWorkerDirs(Path campaignDir) throws IOException {
        try (Stream<Path> stream = Files.list(campaignDir)) {
            return stream
                    .filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().startsWith("worker-"))
                    .sorted(Comparator.comparingInt(CampaignScanParser::workerRank))
                    .toList();
        }
    }

    private static int workerRank(Path workerDir) {
        String name = workerDir.getFileName().toString();
        try {
            return Integer.parseInt(name.substring("worker-".length()));
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    private static WorkerRun parseWorker(Path campaignDir, Path workerDir) throws IOException {
        String name = workerDir.getFileName().toString();
        RtTableFile table = null;
        TableParams params = null;
        TableSeal seal = null;
        Argon2TableConfig argon2 = null;
        try (Stream<Path> files = Files.list(workerDir)) {
            List<Path> tables = files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".rt"))
                    .toList();
            if (!tables.isEmpty()) {
                Path tablePath = tables.get(0);
                String fileName = tablePath.getFileName().toString();
                table = RtTableFile.parse(fileName);
                params = TableParamsReader.readIfPresent(workerDir.resolve(fileName + ".params")).orElse(null);
                seal = TableSealReader.readIfPresent(workerDir.resolve(fileName + ".integrity")).orElse(null);
                argon2 = Argon2ConfigReader.readIfPresent(workerDir.resolve(fileName + ".argon2")).orElse(null);
            }
        }
        RunMetrics genMetrics = MetricsReader.readIfPresent(workerDir.resolve("metrics.json")).orElse(null);
        RunMetrics sortMetrics = MetricsReader.readIfPresent(workerDir.resolve("sort-metrics.json")).orElse(null);

        Path crackWorkerDir = campaignDir.resolve("crack").resolve(name);
        RunMetrics crackMetrics = MetricsReader.readIfPresent(crackWorkerDir.resolve("metrics.json")).orElse(null);
        CrackResultsSummary crackResults = null;
        Path crackCsv = crackWorkerDir.resolve("results.csv");
        if (Files.isRegularFile(crackCsv)) {
            crackResults = ResultsCsvReader.summarize(crackCsv);
        }

        return new WorkerRun(name, table, params, seal, argon2, genMetrics, sortMetrics, crackMetrics, crackResults);
    }

    private static CrackConsolidation parseCrackConsolidation(Path campaignDir, List<Path> workerDirs) throws IOException {
        Path crackDir = campaignDir.resolve("crack");
        if (!Files.isDirectory(crackDir)) {
            return null;
        }
        Map<String, CrackResultsSummary> byWorker = new LinkedHashMap<>();
        List<Path> workerCsvs = new ArrayList<>();
        for (Path workerDir : workerDirs) {
            String name = workerDir.getFileName().toString();
            Path csv = crackDir.resolve(name).resolve("results.csv");
            if (Files.isRegularFile(csv)) {
                byWorker.put(name, ResultsCsvReader.summarize(csv));
                workerCsvs.add(csv);
            }
        }
        if (byWorker.isEmpty()) {
            return null;
        }
        CrackResultsSummary merged = CrackResultsMerger.mergeSummary(workerCsvs);
        return new CrackConsolidation(Map.copyOf(byWorker), merged, CrackResultsMerger.RULE_FOUND_WINS);
    }

    private static long totalSize(Path dir) throws IOException {
        long total = 0;
        try (Stream<Path> stream = Files.walk(dir)) {
            for (Path path : stream.filter(Files::isRegularFile).toList()) {
                try {
                    total += Files.size(path);
                } catch (IOException ignored) {
                    // fichier supprimé pendant le parcours
                }
            }
        }
        return total;
    }
}
