package fr.mirage.server;

import fr.mirage.common.etl.CampaignLocator;
import fr.mirage.common.io.CampaignScanParser;
import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.quality.CheckIssue;
import fr.mirage.common.quality.ConsistencyChecker;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Démonstration CLI du pipeline MIRAGE : découverte des campagnes réelles,
 * lecture complète et contrôles qualité, sans modifier les fichiers d'origine.
 */
public class Main {

    public static void main(String[] args) throws Exception {
        Path root = args.length > 0 ? Path.of(args[0]) : findTestData();
        System.out.println("=== MIRAGE ETL — démonstration CLI ===");
        System.out.println("Racine des résultats : " + root.toAbsolutePath());

        List<Path> campaigns = CampaignLocator.findCampaigns(root, 2);
        System.out.println();
        System.out.println("Campagnes découvertes : " + campaigns.size());
        for (Path campaign : campaigns) {
            System.out.println("  - " + campaign.getFileName());
        }

        for (Path campaign : campaigns) {
            System.out.println();
            System.out.println("--- " + campaign.getFileName() + " ---");
            CampaignScan scan = CampaignScanParser.parse(campaign);
            System.out.println("Profil        : " + scan.profile().id());
            if (scan.metadata() != null) {
                var metadata = scan.metadata();
                System.out.println("Algorithme    : " + metadata.algorithm());
                System.out.println("Charset       : " + metadata.charset());
                System.out.println("Workers       : " + metadata.workers());
                System.out.println("Chaînes       : " + metadata.totalChains() + " (longueur " + metadata.chainLength() + ")");
            }
            long tables = scan.workers().stream().filter(worker -> worker.table() != null).count();
            System.out.println("Tables .rt    : " + tables + "/" + scan.workers().size());
            if (scan.crack() != null) {
                var merged = scan.crack().merged();
                System.out.printf("Crackage      : %d/%d trouvés (%.3f %%) sur %d lignes%n",
                        merged.found(), merged.rows(), merged.foundPct(), merged.rows());
            }
            List<CheckIssue> issues = ConsistencyChecker.check(scan);
            long fails = issues.stream().filter(issue -> issue.severity() == CheckIssue.Severity.FAIL).count();
            long warns = issues.stream().filter(issue -> issue.severity() == CheckIssue.Severity.WARN).count();
            System.out.println("Contrôles     : " + issues.size() + " (" + fails + " échec(s), " + warns + " avertissement(s))");
            issues.stream()
                    .filter(issue -> issue.severity() != CheckIssue.Severity.OK)
                    .forEach(issue -> System.out.println("    [" + issue.severity() + "] "
                            + issue.name() + " — " + issue.detail()));
            System.out.println("Volume        : " + scan.totalBytes() + " octets");
        }
    }

    /** Remonte jusqu'au répertoire contenant test-data (exécution depuis un module). */
    private static Path findTestData() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            Path candidate = dir.resolve("test-data");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
            dir = dir.getParent();
        }
        return Path.of("test-data");
    }
}
