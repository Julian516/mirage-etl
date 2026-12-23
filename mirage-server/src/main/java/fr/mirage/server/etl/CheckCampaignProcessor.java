package fr.mirage.server.etl;

import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.quality.CheckIssue;
import fr.mirage.common.quality.ConsistencyChecker;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Étape ETL « validation » : contrôles d'intégrité et de cohérence de la
 * campagne (workers, chaînes, corpus, consolidation, rapports).
 */
@Component
public class CheckCampaignProcessor implements Processor {

    private static final Logger log = LoggerFactory.getLogger(CheckCampaignProcessor.class);

    @Override
    public void process(Exchange exchange) {
        CampaignScan scan = exchange.getMessage().getBody(CampaignScan.class);
        if (scan == null) {
            throw new IllegalStateException("Corps attendu : CampaignScan");
        }
        List<CheckIssue> issues = ConsistencyChecker.check(scan);
        long fails = issues.stream().filter(issue -> issue.severity() == CheckIssue.Severity.FAIL).count();
        long warns = issues.stream().filter(issue -> issue.severity() == CheckIssue.Severity.WARN).count();
        exchange.getMessage().setBody(scan.withIssues(issues));
        log.info("Contrôles {} : {} issue(s), {} échec(s), {} avertissement(s)",
                scan.campaignId(), issues.size(), fails, warns);
    }
}
