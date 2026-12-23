package fr.mirage.server.analysis;

import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.stat.CampaignComparator;
import fr.mirage.common.stat.CampaignComparison;
import fr.mirage.common.stat.CampaignStatistics;
import fr.mirage.server.etl.CampaignScanService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Analyses scientifiques des campagnes : statistiques descriptives,
 * efficacité du crackage, espace effectif, comparaisons intercampagnes.
 */
@Service
public class AnalysisService {

    private final CampaignScanService scanService;

    public AnalysisService(CampaignScanService scanService) {
        this.scanService = scanService;
    }

    /** Statistiques complètes d'une campagne. */
    public CampaignStatistics statistics(String campaignId) throws IOException {
        CampaignScan scan = scanService.scan(campaignId);
        return CampaignStatistics.analyze(scan);
    }

    /** Comparaison scientifique de plusieurs campagnes. */
    public CampaignComparison compare(List<String> campaignIds) throws IOException {
        List<CampaignScan> scans = new ArrayList<>(campaignIds.size());
        for (String campaignId : campaignIds) {
            scans.add(scanService.scan(campaignId));
        }
        return CampaignComparator.compare(scans);
    }
}
