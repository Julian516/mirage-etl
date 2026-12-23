package fr.mirage.server.web;

import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.profile.ProfileDetector;
import fr.mirage.server.etl.CampaignScanService;
import fr.mirage.server.storage.CampaignRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API REST des campagnes : découverte, sélection, lecture.
 */
@RestController
@RequestMapping("/api/campaigns")
public class CampaignController {

    private static final Logger log = LoggerFactory.getLogger(CampaignController.class);

    private final CampaignScanService scanService;
    private final CampaignRegistry registry;
    private final ProducerTemplate producerTemplate;

    public CampaignController(CampaignScanService scanService, CampaignRegistry registry,
                              CamelContext camelContext) {
        this.scanService = scanService;
        this.registry = registry;
        this.producerTemplate = camelContext.createProducerTemplate();
    }

    /** Liste des campagnes : registre d'abord, découverte à la volée sinon. */
    @GetMapping
    public List<Map<String, Object>> listCampaigns() {
        List<Map<String, Object>> registered = registry.listCampaigns();
        if (!registered.isEmpty()) {
            return registered;
        }
        List<Map<String, Object>> live = new ArrayList<>();
        try {
            for (Path dir : scanService.listCampaigns()) {
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("campaign_id", dir.getFileName().toString());
                summary.put("path", dir.toString());
                summary.put("profile", ProfileDetector.detect(dir).id());
                live.add(summary);
            }
        } catch (IOException e) {
            log.warn("Découverte à la volée impossible : {}", e.getMessage());
        }
        return live;
    }

    /** Relance la découverte et met à jour le registre. */
    @PostMapping("/refresh")
    public List<Map<String, Object>> refresh() {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> discovered = producerTemplate.requestBody(
                fr.mirage.server.etl.EtlRoutes.DIRECT_CAMPAIGNS_SCAN, null, List.class);
        return discovered;
    }

    /** Lecture complète d'une campagne (métadonnées, contrôles, consolidation). */
    @GetMapping("/{campaignId}")
    public CampaignScan getCampaign(@PathVariable String campaignId) {
        try {
            return scanService.scan(campaignId);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }

    @GetMapping("/{campaignId}/metadata")
    public Object getMetadata(@PathVariable String campaignId) {
        CampaignScan scan = getCampaign(campaignId);
        return scan.metadata() == null ? Map.of() : scan.metadata();
    }

    @GetMapping("/{campaignId}/report")
    public Object getReport(@PathVariable String campaignId) {
        CampaignScan scan = getCampaign(campaignId);
        return scan.report() == null ? Map.of() : scan.report();
    }

    @GetMapping("/{campaignId}/check-report")
    public Object getCheckReport(@PathVariable String campaignId) {
        CampaignScan scan = getCampaign(campaignId);
        return scan.checkReport() == null ? Map.of() : scan.checkReport();
    }

    /** Résultats des contrôles qualité. */
    @GetMapping("/{campaignId}/quality")
    public Object getQuality(@PathVariable String campaignId) {
        CampaignScan scan = getCampaign(campaignId);
        long fails = scan.issues().stream()
                .filter(issue -> issue.severity() == fr.mirage.common.quality.CheckIssue.Severity.FAIL).count();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("campaignId", campaignId);
        view.put("total", scan.issues().size());
        view.put("fail", fails);
        view.put("issues", scan.issues());
        return view;
    }

    /** Télémétrie des workers (génération, tri, crackage). */
    @GetMapping("/{campaignId}/metrics")
    public Object getMetrics(@PathVariable String campaignId) {
        CampaignScan scan = getCampaign(campaignId);
        List<Map<String, Object>> workers = new ArrayList<>();
        for (CampaignScan.WorkerRun worker : scan.workers()) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("worker", worker.name());
            view.put("gen", worker.genMetrics());
            view.put("sort", worker.sortMetrics());
            view.put("crack", worker.crackMetrics());
            workers.add(view);
        }
        return workers;
    }

    /** Consolidation du crackage. */
    @GetMapping("/{campaignId}/results")
    public Object getResults(@PathVariable String campaignId) {
        CampaignScan scan = getCampaign(campaignId);
        return scan.crack() == null ? Map.of("campaignId", campaignId) : scan.crack();
    }
}
