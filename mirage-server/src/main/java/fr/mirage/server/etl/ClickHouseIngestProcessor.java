package fr.mirage.server.etl;

import fr.mirage.common.model.CampaignScan;
import fr.mirage.server.storage.ClickHouseStore;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Étape ETL « ingestion » : écriture des données scientifiques dans
 * ClickHouse (exécutions, télémétrie, résultats de crackage, agrégats).
 */
@Component
public class ClickHouseIngestProcessor implements Processor {

    private static final Logger log = LoggerFactory.getLogger(ClickHouseIngestProcessor.class);

    private final ClickHouseStore store;

    public ClickHouseIngestProcessor(ClickHouseStore store) {
        this.store = store;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        CampaignScan scan = exchange.getMessage().getBody(CampaignScan.class);
        if (scan == null) {
            throw new IllegalStateException("Corps attendu : CampaignScan");
        }
        if (!store.isEnabled()) {
            log.info("Ingestion ClickHouse désactivée — campagne {} ignorée", scan.campaignId());
            return;
        }
        String campaignId = scan.campaignId();

        store.saveExecutions(campaignId, scan.executions());
        for (CampaignScan.WorkerRun worker : scan.workers()) {
            store.saveWorkerMetrics(campaignId, worker.name(), worker.genMetrics());
            store.saveWorkerMetrics(campaignId, worker.name(), worker.sortMetrics());
            store.saveWorkerMetrics(campaignId, worker.name(), worker.crackMetrics());
        }

        // Résultats de crackage : consolidation + workers
        Path staging = exchange.getMessage().getHeader("stagingDir", String.class) != null
                ? Path.of(exchange.getMessage().getHeader("stagingDir", String.class))
                : null;
        if (staging != null) {
            Path mergedCsv = staging.resolve("consolidated-results.csv");
            if (Files.isRegularFile(mergedCsv)) {
                store.saveCrackResults(campaignId, "merged", mergedCsv);
            }
        }
        for (CampaignScan.WorkerRun worker : scan.workers()) {
            Path csv = scan.path().resolve("crack").resolve(worker.name()).resolve("results.csv");
            if (Files.isRegularFile(csv)) {
                store.saveCrackResults(campaignId, worker.name(), csv);
            }
        }

        store.saveAggregates(scan);
        if (scan.crack() != null) {
            store.saveConsolidation(campaignId, scan.crack().merged());
        }
        log.info("Ingestion ClickHouse terminée pour {}", campaignId);
    }
}
