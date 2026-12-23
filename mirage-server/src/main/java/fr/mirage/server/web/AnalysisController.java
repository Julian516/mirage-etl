package fr.mirage.server.web;

import fr.mirage.common.stat.CampaignComparison;
import fr.mirage.common.stat.CampaignStatistics;
import fr.mirage.server.analysis.AnalysisService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * API REST des analyses scientifiques (Hipparchus).
 */
@RestController
public class AnalysisController {

    private final AnalysisService analysisService;

    public AnalysisController(AnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    /** Statistiques scientifiques complètes d'une campagne. */
    @GetMapping("/api/campaigns/{campaignId}/statistics")
    public CampaignStatistics statistics(@PathVariable String campaignId) {
        try {
            return analysisService.statistics(campaignId);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }

    /** Comparaison scientifique de campagnes (ex. {@code ?campaigns=id1,id2}). */
    @GetMapping("/api/analysis/compare")
    public Object compare(@RequestParam("campaigns") String campaigns) {
        List<String> ids = Arrays.stream(campaigns.split(","))
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .toList();
        if (ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Paramètre campaigns requis (identifiants séparés par des virgules)");
        }
        try {
            CampaignComparison comparison = analysisService.compare(ids);
            return comparison.asRows();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }
}
