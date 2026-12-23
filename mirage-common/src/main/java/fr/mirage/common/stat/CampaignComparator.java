package fr.mirage.common.stat;

import fr.mirage.common.model.CampaignScan;

import java.util.List;

/**
 * Comparaison scientifique de plusieurs campagnes (voir
 * {@link CampaignComparison}).
 */
public final class CampaignComparator {

    private CampaignComparator() {
    }

    public static CampaignComparison compare(List<CampaignScan> scans) {
        return CampaignComparison.compare(scans);
    }
}
