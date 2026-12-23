package fr.mirage.common.quality;

import fr.mirage.common.model.CampaignMetadata;
import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.model.CampaignScan.CrackResultsSummary;
import fr.mirage.common.model.CampaignScan.WorkerRun;
import fr.mirage.common.model.CheckReport;
import fr.mirage.common.model.ExecutionRecord;
import fr.mirage.common.model.RunMetrics;
import fr.mirage.common.model.StepStatus;
import fr.mirage.common.quality.CheckIssue.Severity;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Contrôles d'intégrité et de cohérence d'une campagne, adossés aux
 * propriétés réellement observées des données MIRAGE (voir
 * {@code docs/CATALOGUE-DONNEES.md}, §4).
 *
 * <p>Chaque contrôle produit un {@link CheckIssue} : les anomalies structurelles
 * sont {@code FAIL}, les divergences mineures (statuts partiellement écrits…)
 * sont {@code WARN}, les confirmations sont {@code OK}.
 */
public final class ConsistencyChecker {

    public static final String STEP_STATUSES = "gen,sort,crack,report";

    private ConsistencyChecker() {
    }

    public static List<CheckIssue> check(CampaignScan scan) {
        List<CheckIssue> issues = new ArrayList<>();
        checkWorkerCount(scan, issues);
        checkStartChainRule(scan, issues);
        checkGenCompleteness(scan, issues);
        checkStepStatuses(scan, issues);
        checkCorpus(scan, issues);
        checkCrackConsolidation(scan, issues);
        checkReportAggregates(scan, issues);
        checkCharsetFingerprint(scan, issues);
        checkArgon2Consistency(scan, issues);
        checkEmbeddedCheckReport(scan, issues);
        return issues;
    }

    /** Le nombre de workers déclaré doit correspondre aux répertoires et aux tables. */
    private static void checkWorkerCount(CampaignScan scan, List<CheckIssue> issues) {
        CampaignMetadata metadata = scan.metadata();
        if (metadata == null || metadata.workers() == null) {
            issues.add(new CheckIssue("metadata.workers", "nombre de workers déclaré",
                    Severity.SKIP, "metadata.json absent ou incomplet"));
            return;
        }
        int declared = metadata.workers();
        int found = scan.workers().size();
        if (declared == found) {
            issues.add(new CheckIssue("metadata.workers", "nombre de workers déclaré",
                    Severity.OK, "workers=" + declared + ", " + found + " répertoire(s) worker-* trouvé(s)"));
        } else {
            issues.add(new CheckIssue("metadata.workers", "nombre de workers déclaré",
                    Severity.FAIL, "metadata.json annonce " + declared + " workers mais " + found + " répertoires worker-*"));
        }
    }

    /** Règle de départ des tables : start == rank × chains_per_worker. */
    private static void checkStartChainRule(CampaignScan scan, List<CheckIssue> issues) {
        CampaignMetadata metadata = scan.metadata();
        if (metadata == null || metadata.chainsPerWorker() == null) {
            return;
        }
        long chainsPerWorker = metadata.chainsPerWorker();
        int mismatches = 0;
        StringBuilder detail = new StringBuilder();
        for (int rank = 0; rank < scan.workers().size(); rank++) {
            WorkerRun worker = scan.workers().get(rank);
            if (worker.params() == null) {
                continue;
            }
            long expected = rank * chainsPerWorker;
            if (worker.params().start() != expected) {
                mismatches++;
                detail.append(worker.name()).append(": start=").append(worker.params().start())
                        .append(" (attendu ").append(expected).append(") ; ");
            }
        }
        if (mismatches == 0) {
            issues.add(new CheckIssue("gen.start-rule", "règle start = rank × chains_per_worker",
                    Severity.OK, scan.workers().size() + " table(s) conforme(s)"));
        } else {
            issues.add(new CheckIssue("gen.start-rule", "règle start = rank × chains_per_worker",
                    Severity.FAIL, detail.toString().trim()));
        }
    }

    /** Chaque worker doit avoir généré exactement chains_per_worker chaînes. */
    private static void checkGenCompleteness(CampaignScan scan, List<CheckIssue> issues) {
        CampaignMetadata metadata = scan.metadata();
        if (metadata == null || metadata.chainsPerWorker() == null) {
            return;
        }
        long chainsPerWorker = metadata.chainsPerWorker();
        long withMetrics = scan.workers().stream().filter(worker -> worker.genMetrics() != null).count();
        if (withMetrics == 0) {
            // format antérieur : la télémétrie n'existait pas encore
            issues.add(new CheckIssue("gen.chains", "chaînes générées par worker",
                    Severity.SKIP, "télémétrie absente (format de campagne antérieur)"));
            return;
        }
        int ok = 0;
        int fail = 0;
        StringBuilder detail = new StringBuilder();
        for (WorkerRun worker : scan.workers()) {
            RunMetrics metrics = worker.genMetrics();
            if (metrics == null) {
                fail++;
                detail.append(worker.name()).append(": metrics.json absent ; ");
                continue;
            }
            long completed = metrics.counter("chains_completed", -1L);
            if (completed == chainsPerWorker) {
                ok++;
            } else {
                fail++;
                detail.append(worker.name()).append(": chains_completed=").append(completed)
                        .append(" (attendu ").append(chainsPerWorker).append(") ; ");
            }
        }
        issues.add(new CheckIssue("gen.chains", "chaînes générées par worker",
                fail == 0 ? Severity.OK : Severity.FAIL,
                fail == 0 ? ok + "/" + ok + " worker(s) conforme(s)"
                        : detail.length() > 0 ? detail.toString().trim() : fail + " worker(s) non conforme(s)"));
    }

    /** Cohérence entre les fichiers status-* et execution-*.json. */
    private static void checkStepStatuses(CampaignScan scan, List<CheckIssue> issues) {
        Map<String, ExecutionRecord> executions = scan.executions();
        Map<String, StepStatus> statuses = scan.stepStatuses();
        for (String step : STEP_STATUSES.split(",")) {
            ExecutionRecord execution = executions.get(step);
            StepStatus fileStatus = statuses.get(step);
            if (execution == null) {
                issues.add(new CheckIssue("status." + step + ".execution", "execution-" + step + ".json",
                        fileStatus == null ? Severity.SKIP : Severity.WARN,
                        "execution-" + step + ".json absent"));
                continue;
            }
            StepStatus executionStatus = execution.stepStatus();
            if (fileStatus != null && fileStatus != StepStatus.UNKNOWN
                    && executionStatus != StepStatus.UNKNOWN && fileStatus != executionStatus) {
                issues.add(new CheckIssue("status." + step + ".mismatch", "status-" + step + " vs execution-" + step,
                        Severity.WARN,
                        "status-" + step + "=" + fileStatus + " mais execution-" + step + ".json=" + executionStatus));
            } else if (execution.exitCode() != null && execution.exitCode() == 0
                    && executionStatus != StepStatus.COMPLETED && executionStatus != StepStatus.VALIDATED) {
                issues.add(new CheckIssue("status." + step + ".exit", "exit_code vs statut",
                        Severity.WARN, "exit_code=0 mais statut=" + executionStatus));
            } else {
                issues.add(new CheckIssue("status." + step + ".value", "statut de l'étape " + step,
                        Severity.OK, String.valueOf(executionStatus)));
            }
        }
    }

    /** Le corpus doit exister, son empreinte et son volume doivent correspondre. */
    private static void checkCorpus(CampaignScan scan, List<CheckIssue> issues) {
        CampaignMetadata metadata = scan.metadata();
        if (metadata == null || metadata.corpus() == null) {
            return;
        }
        Path corpusPath = scan.path().resolve(metadata.corpus().path() == null ? "references.txt" : metadata.corpus().path());
        if (!Files.isRegularFile(corpusPath)) {
            issues.add(new CheckIssue("corpus.file", "fichier corpus", Severity.FAIL,
                    "introuvable : " + corpusPath.getFileName()));
            return;
        }
        try {
            long rows = Files.lines(corpusPath).count();
            if (metadata.corpus().rows() != null && rows != metadata.corpus().rows()) {
                issues.add(new CheckIssue("corpus.rows", "nombre de lignes du corpus", Severity.FAIL,
                        "fichier=" + rows + ", metadata.json=" + metadata.corpus().rows()));
            } else {
                issues.add(new CheckIssue("corpus.rows", "nombre de lignes du corpus",
                        Severity.OK, rows + " ligne(s)"));
            }
            String sha256 = sha256(corpusPath);
            if (metadata.corpus().sha256() != null && !metadata.corpus().sha256().equalsIgnoreCase(sha256)) {
                issues.add(new CheckIssue("corpus.sha256", "empreinte du corpus", Severity.FAIL,
                        "fichier=" + sha256 + ", metadata.json=" + metadata.corpus().sha256()));
            } else if (metadata.corpus().sha256() != null) {
                issues.add(new CheckIssue("corpus.sha256", "empreinte du corpus", Severity.OK, "cohérente"));
            }
        } catch (IOException e) {
            issues.add(new CheckIssue("corpus.read", "lecture du corpus", Severity.FAIL, e.getMessage()));
        }
    }

    /** L'union « found gagne » doit être cohérente avec les résultats des workers. */
    private static void checkCrackConsolidation(CampaignScan scan, List<CheckIssue> issues) {
        CampaignScan.CrackConsolidation consolidation = scan.crack();
        if (consolidation == null || consolidation.byWorker() == null || consolidation.byWorker().isEmpty()) {
            issues.add(new CheckIssue("crack.consolidation", "consolidation du crackage",
                    Severity.SKIP, "aucun results.csv de worker"));
            return;
        }
        CrackResultsSummary merged = consolidation.merged();
        long sumFound = consolidation.byWorker().values().stream().mapToLong(CrackResultsSummary::found).sum();
        if (merged.rows() == 0) {
            issues.add(new CheckIssue("crack.consolidation", "consolidation du crackage",
                    Severity.FAIL, "aucune ligne consolidée"));
            return;
        }
        // found gagne : le total consolidé ne peut pas dépasser la somme des found
        if (merged.found() > sumFound) {
            issues.add(new CheckIssue("crack.consolidation", "consolidation du crackage", Severity.FAIL,
                    "union=" + merged.found() + " > somme des workers=" + sumFound));
        } else {
            issues.add(new CheckIssue("crack.consolidation", "consolidation du crackage", Severity.OK,
                    merged.found() + " found / " + merged.missing() + " missing sur " + merged.rows()
                            + " lignes (" + String.format("%.3f", merged.foundPct()) + " %), règle "
                            + consolidation.mergeRule()));
        }
        // le nombre de lignes consolidées doit correspondre au corpus
        CampaignMetadata metadata = scan.metadata();
        if (metadata != null && metadata.corpus() != null && metadata.corpus().rows() != null
                && merged.rows() != metadata.corpus().rows()) {
            issues.add(new CheckIssue("crack.corpus-rows", "lignes consolidées vs corpus", Severity.FAIL,
                    "consolidation=" + merged.rows() + ", corpus=" + metadata.corpus().rows()));
        }
    }

    /** Les agrégats du rapport de campagne doivent refléter la consolidation. */
    private static void checkReportAggregates(CampaignScan scan, List<CheckIssue> issues) {
        if (scan.report() == null || scan.report().aggregates() == null) {
            issues.add(new CheckIssue("report.aggregates", "agrégats du rapport de campagne",
                    Severity.SKIP, "campaign-report.json absent"));
            return;
        }
        CampaignReportAggregatesView aggregates = new CampaignReportAggregatesView(scan.report().aggregates());
        CrackResultsSummary merged = scan.crack() != null ? scan.crack().merged() : null;
        List<String> failures = new ArrayList<>();
        if (merged != null && aggregates.targetsFound() != null && merged.found() != aggregates.targetsFound()) {
            failures.add("targets_found rapport=" + aggregates.targetsFound() + ", union workers=" + merged.found());
        }
        long sumFalseAlarms = 0;
        if (scan.workers() != null) {
            for (WorkerRun worker : scan.workers()) {
                if (worker.crackMetrics() != null) {
                    sumFalseAlarms += worker.crackMetrics().counter("false_alarms", 0L);
                }
            }
        }
        if (aggregates.falseAlarms() != null && sumFalseAlarms > 0 && aggregates.falseAlarms() != sumFalseAlarms) {
            failures.add("false_alarms rapport=" + aggregates.falseAlarms() + ", somme workers=" + sumFalseAlarms);
        }
        if (failures.isEmpty()) {
            issues.add(new CheckIssue("report.aggregates", "agrégats du rapport de campagne",
                    Severity.OK, "cohérents avec la consolidation"));
        } else {
            issues.add(new CheckIssue("report.aggregates", "agrégats du rapport de campagne",
                    Severity.FAIL, String.join(" ; ", failures)));
        }
    }

    /** L'empreinte de l'alphabet doit être identique partout (params, seal). */
    private static void checkCharsetFingerprint(CampaignScan scan, List<CheckIssue> issues) {
        String reference = null;
        int ok = 0;
        int fail = 0;
        StringBuilder detail = new StringBuilder();
        for (WorkerRun worker : scan.workers()) {
            String fingerprint = worker.params() != null ? worker.params().charsetFingerprint() : null;
            if (fingerprint == null && worker.seal() != null) {
                fingerprint = worker.seal().charsetFingerprint();
            }
            if (fingerprint == null) {
                continue;
            }
            if (reference == null) {
                reference = fingerprint;
                ok++;
            } else if (fingerprint.equals(reference)) {
                ok++;
            } else {
                fail++;
                detail.append(worker.name()).append(" empreinte divergente ; ");
            }
        }
        if (reference == null) {
            issues.add(new CheckIssue("gen.charset", "empreinte de l'alphabet", Severity.SKIP, "aucune empreinte lue"));
        } else if (fail == 0) {
            issues.add(new CheckIssue("gen.charset", "empreinte de l'alphabet", Severity.OK,
                    ok + " table(s) avec empreinte identique"));
        } else {
            issues.add(new CheckIssue("gen.charset", "empreinte de l'alphabet", Severity.FAIL,
                    detail.toString().trim()));
        }
    }

    /** Profil argon2 : le fichier .rt.argon2 doit exister et être cohérent. */
    private static void checkArgon2Consistency(CampaignScan scan, List<CheckIssue> issues) {
        CampaignMetadata metadata = scan.metadata();
        if (metadata == null || metadata.algorithm() == null || !metadata.algorithm().startsWith("argon2")) {
            return;
        }
        int withConfig = 0;
        int withoutConfig = 0;
        for (WorkerRun worker : scan.workers()) {
            if (worker.argon2() == null) {
                withoutConfig++;
            } else {
                withConfig++;
            }
        }
        if (withConfig > 0 && withoutConfig == 0) {
            issues.add(new CheckIssue("argon2.config", "configuration Argon2 des tables", Severity.OK,
                    withConfig + " fichier(s) .rt.argon2 présent(s)"));
        } else if (withConfig == 0 && !scan.workers().isEmpty()) {
            issues.add(new CheckIssue("argon2.config", "configuration Argon2 des tables", Severity.SKIP,
                    "aucun fichier .rt.argon2 (format de campagne antérieur)"));
        } else {
            issues.add(new CheckIssue("argon2.config", "configuration Argon2 des tables", Severity.FAIL,
                    withConfig + " présent(s), " + withoutConfig + " manquant(s)"));
        }
    }

    /** Report du check-report.json embarqué (contrôles du moteur lui-même). */
    private static void checkEmbeddedCheckReport(CampaignScan scan, List<CheckIssue> issues) {
        CheckReport report = scan.checkReport();
        if (report == null) {
            issues.add(new CheckIssue("check-report", "check-report.json embarqué",
                    Severity.SKIP, "absent"));
            return;
        }
        CheckReport.Summary summary = report.summary();
        if (summary == null) {
            return;
        }
        if (summary.fail() != null && summary.fail() > 0) {
            issues.add(new CheckIssue("check-report", "check-report.json embarqué", Severity.FAIL,
                    summary.total() + " contrôles : " + summary.ok() + " ok, " + summary.fail() + " échec(s), "
                            + summary.skip() + " ignoré(s)"));
        } else {
            issues.add(new CheckIssue("check-report", "check-report.json embarqué", Severity.OK,
                    summary.total() + " contrôles : " + summary.ok() + " ok, "
                            + (summary.skip() == null ? 0 : summary.skip()) + " ignoré(s)"));
        }
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            try (InputStream in = Files.newInputStream(file)) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest.digest()) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 indisponible", e);
        }
    }

    /** Vue simplifiée des agrégats du rapport (lecture tolérante). */
    private record CampaignReportAggregatesView(Long targetsFound, Long falseAlarms) {
        CampaignReportAggregatesView(fr.mirage.common.model.CampaignReport.Aggregates aggregates) {
            this(aggregates.targetsFound(), aggregates.falseAlarms());
        }
    }
}
