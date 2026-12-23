package fr.mirage.server.etl;

import fr.mirage.common.model.CampaignScan;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Étape ETL « extraction » : lecture complète de la campagne désignée par
 * l'en-tête {@code campaignId} (métadonnées, exécutions, tables, télémétrie,
 * résultats de crackage). Les fichiers originaux ne sont jamais modifiés.
 */
@Component
public class ParseCampaignProcessor implements Processor {

    public static final String HEADER_CAMPAIGN_ID = "campaignId";

    private static final Logger log = LoggerFactory.getLogger(ParseCampaignProcessor.class);

    private final CampaignScanService scanService;

    public ParseCampaignProcessor(CampaignScanService scanService) {
        this.scanService = scanService;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        String campaignId = exchange.getMessage().getHeader(HEADER_CAMPAIGN_ID, String.class);
        if (campaignId == null && exchange.getMessage().getBody() instanceof String body && !body.isBlank()) {
            campaignId = body;
            exchange.getMessage().setHeader(HEADER_CAMPAIGN_ID, campaignId);
        }
        if (campaignId == null) {
            throw new IllegalArgumentException("Identifiant de campagne manquant (en-tête " + HEADER_CAMPAIGN_ID + ")");
        }
        CampaignScan scan = scanService.scan(campaignId);
        exchange.getMessage().setBody(scan);
        log.info("Campagne {} lue : {} workers, {} octets, {} lignes consolidées",
                campaignId, scan.workers().size(), scan.totalBytes(),
                scan.crack() != null ? scan.crack().merged().rows() : 0);
    }
}
