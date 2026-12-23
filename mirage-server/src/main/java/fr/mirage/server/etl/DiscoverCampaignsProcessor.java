package fr.mirage.server.etl;

import fr.mirage.common.profile.ProfileDetector;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Découverte des campagnes sous la racine des résultats et mise à jour du
 * registre (version légère : identifiant, chemin, profil — sans lecture
 * complète, réservée au déclenchement d'un ETL).
 */
@Component
public class DiscoverCampaignsProcessor implements Processor {

    private static final Logger log = LoggerFactory.getLogger(DiscoverCampaignsProcessor.class);

    private final CampaignScanService scanService;
    private final fr.mirage.server.storage.CampaignRegistry registry;

    public DiscoverCampaignsProcessor(CampaignScanService scanService,
                                      fr.mirage.server.storage.CampaignRegistry registry) {
        this.scanService = scanService;
        this.registry = registry;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        List<Path> campaigns = scanService.listCampaigns();
        List<Map<String, Object>> summaries = new ArrayList<>(campaigns.size());
        for (Path dir : campaigns) {
            String campaignId = dir.getFileName().toString();
            String profile = ProfileDetector.detect(dir).id();
            registry.upsertDiscovered(campaignId, dir.toString(), profile);
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("campaignId", campaignId);
            summary.put("profile", profile);
            summaries.add(summary);
        }
        exchange.getMessage().setBody(summaries);
        log.info("Découverte : {} campagne(s)", campaigns.size());
    }
}
