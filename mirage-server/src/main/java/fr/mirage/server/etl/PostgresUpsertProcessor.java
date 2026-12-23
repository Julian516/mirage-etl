package fr.mirage.server.etl;

import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.quality.CheckIssue;
import fr.mirage.server.storage.CampaignRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.springframework.stereotype.Component;

/**
 * Étape ETL « historisation » : mise à jour du registre PostgreSQL
 * (campagne, contrôles, historique des traitements).
 */
@Component
public class PostgresUpsertProcessor implements Processor {

    private final CampaignRegistry registry;

    public PostgresUpsertProcessor(CampaignRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void process(Exchange exchange) {
        CampaignScan scan = exchange.getMessage().getBody(CampaignScan.class);
        if (scan == null) {
            throw new IllegalStateException("Corps attendu : CampaignScan");
        }
        registry.upsertCampaign(scan);
        registry.recordIssues(scan.campaignId(), scan.issues());

        long fails = scan.issues().stream().filter(i -> i.severity() == CheckIssue.Severity.FAIL).count();
        exchange.getMessage().setBody(new EtlRunResult(
                scan.campaignId(),
                scan.profile().id(),
                fails == 0,
                scan.issues().size(),
                (int) fails,
                fails == 0 ? "ETL terminé" : "ETL terminé avec " + fails + " échec(s) de contrôle",
                java.time.OffsetDateTime.now()));
    }
}
