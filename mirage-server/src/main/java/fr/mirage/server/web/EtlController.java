package fr.mirage.server.web;

import fr.mirage.server.etl.EtlRunResult;
import fr.mirage.server.etl.EtlRoutes;
import fr.mirage.server.etl.ParseCampaignProcessor;
import fr.mirage.server.etl.CampaignScanService;
import fr.mirage.server.storage.CampaignRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * API REST du moteur ETL : déclenchement des traitements et historique.
 */
@RestController
@RequestMapping("/api/etl")
public class EtlController {

    private final ProducerTemplate producerTemplate;
    private final CampaignRegistry registry;
    private final CampaignScanService scanService;

    public EtlController(CamelContext camelContext, CampaignRegistry registry, CampaignScanService scanService) {
        this.producerTemplate = camelContext.createProducerTemplate();
        this.registry = registry;
        this.scanService = scanService;
    }

    /**
     * Déclenche l'ETL complet d'une campagne : extraction, validation,
     * consolidation, ingestion ClickHouse, historisation PostgreSQL.
     * (Traitement synchrone : la réponse arrive en fin de traitement.)
     */
    @PostMapping("/run/{campaignId}")
    public EtlRunResult run(@PathVariable String campaignId) {
        long runId = registry.beginRun(campaignId, "etl");
        try {
            EtlRunResult result = producerTemplate.requestBodyAndHeader(
                    EtlRoutes.DIRECT_ETL_RUN, campaignId,
                    ParseCampaignProcessor.HEADER_CAMPAIGN_ID, campaignId,
                    EtlRunResult.class);
            registry.finishRun(runId, result.success() ? "OK" : "FAILED", result.message());
            scanService.invalidate(campaignId);
            return result;
        } catch (Exception e) {
            registry.finishRun(runId, "FAILED", e.getMessage());
            return EtlRunResult.failed(campaignId, e.getMessage());
        }
    }

    /** Historique des traitements (global ou filtré par campagne). */
    @GetMapping("/runs")
    public List<Map<String, Object>> runs(@RequestParam(name = "campaign", required = false) String campaign) {
        return registry.listRuns(campaign);
    }
}
