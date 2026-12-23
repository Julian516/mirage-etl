package fr.mirage.server.etl;

import fr.mirage.common.etl.CrackResultsMerger;
import fr.mirage.common.io.JsonSupport;
import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.quality.CheckIssue;
import fr.mirage.server.config.MirageProperties;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Étape ETL « consolidation » : fusion « found gagne » des
 * {@code results.csv} des workers et écriture des sorties dans l'espace de
 * travail (jamais dans les répertoires d'origine).
 *
 * <p>Sorties produites dans {@code {workspace}/staging/{campaignId}/} :
 * <ul>
 *   <li>{@code consolidated-results.csv} — union des résultats ;</li>
 *   <li>{@code consolidation.json} — synthèse par worker et fusion ;</li>
 *   <li>{@code quality.json} — résultats des contrôles ;</li>
 *   <li>{@code campaign-summary.json} — synthèse lisible de la campagne.</li>
 * </ul>
 */
@Component
public class ConsolidateProcessor implements Processor {

    private static final Logger log = LoggerFactory.getLogger(ConsolidateProcessor.class);

    private final MirageProperties properties;

    public ConsolidateProcessor(MirageProperties properties) {
        this.properties = properties;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        CampaignScan scan = exchange.getMessage().getBody(CampaignScan.class);
        if (scan == null) {
            throw new IllegalStateException("Corps attendu : CampaignScan");
        }
        Path staging = stagingDir(scan.campaignId());
        Files.createDirectories(staging);

        Path mergedCsv = staging.resolve("consolidated-results.csv");
        if (scan.crack() != null && scan.workers() != null) {
            List<Path> workerCsvs = new ArrayList<>();
            for (CampaignScan.WorkerRun worker : scan.workers()) {
                Path csv = scan.path().resolve("crack").resolve(worker.name()).resolve("results.csv");
                if (Files.isRegularFile(csv)) {
                    workerCsvs.add(csv);
                }
            }
            if (!workerCsvs.isEmpty()) {
                CrackResultsMerger.merge(workerCsvs, mergedCsv);
                log.info("Consolidation {} écrite dans {}", scan.campaignId(), mergedCsv);
            }
        }

        JsonSupport.write(staging.resolve("consolidation.json"), consolidationView(scan));
        JsonSupport.write(staging.resolve("quality.json"), scan.issues());
        JsonSupport.write(staging.resolve("campaign-summary.json"), summaryView(scan));

        exchange.getMessage().setHeader("stagingDir", staging.toString());
    }

    Path stagingDir(String campaignId) {
        return properties.workspace().toAbsolutePath().normalize()
                .resolve("staging").resolve(campaignId);
    }

    /** Vue JSON de la consolidation (byWorker + merged + règle). */
    private static Map<String, Object> consolidationView(CampaignScan scan) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("campaignId", scan.campaignId());
        view.put("mergeRule", scan.crack() != null ? scan.crack().mergeRule() : null);
        view.put("merged", scan.crack() != null ? scan.crack().merged() : null);
        view.put("byWorker", scan.crack() != null ? scan.crack().byWorker() : Map.of());
        return view;
    }

    /** Synthèse lisible (sans les données volumineuses). */
    private static Map<String, Object> summaryView(CampaignScan scan) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("campaignId", scan.campaignId());
        view.put("profile", scan.profile().id());
        view.put("scannedAt", scan.scannedAt());
        view.put("totalBytes", scan.totalBytes());
        view.put("metadata", scan.metadata());
        view.put("executions", scan.executions());
        view.put("stepStatuses", scan.stepStatuses());
        view.put("crack", scan.crack());
        view.put("issues", scan.issues().stream().map(issue -> Map.of(
                "id", issue.id(),
                "name", issue.name(),
                "severity", issue.severity().name(),
                "detail", issue.detail() == null ? "" : issue.detail())).toList());
        long fails = scan.issues().stream().filter(i -> i.severity() == CheckIssue.Severity.FAIL).count();
        view.put("failCount", fails);
        return view;
    }
}
