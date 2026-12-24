package fr.mirage.server.web;

import fr.mirage.server.etl.CampaignScanService;
import fr.mirage.server.config.MirageProperties;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Configuration du backend, modifiable par l'application desktop :
 * notamment le chemin des campagnes (racine des résultats).
 *
 * <p>Le chemin est celui <em>vu par le backend</em> — sur le cluster, un
 * chemin NFS tel que {@code /srv/cluster/results} ; en développement, le
 * chemin du conteneur Docker ({@code /workspace/test-data}).
 */
@RestController
@RequestMapping("/api/config")
public class ConfigController {

    private final CampaignScanService scanService;
    private final MirageProperties properties;
    private final fr.mirage.server.orchestration.OrchestrationService orchestration;

    public ConfigController(CampaignScanService scanService, MirageProperties properties,
                            fr.mirage.server.orchestration.OrchestrationService orchestration) {
        this.scanService = scanService;
        this.properties = properties;
        this.orchestration = orchestration;
    }

    @GetMapping
    public Map<String, Object> config() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("resultsRoot", scanService.effectiveResultsRoot().toString());
        view.put("defaultResultsRoot", properties.resultsRoot().toString());
        view.put("workspace", properties.workspace().toString());
        view.put("clickhouseEnabled", properties.etl().clickhouseEnabled());
        view.put("postgresEnabled", properties.etl().postgresEnabled());
        Map<String, Object> orchestrationView = new LinkedHashMap<>();
        orchestrationView.put("mode", orchestration.simulation() ? "simulation" : "slurm");
        orchestrationView.put("campaignsRoot", orchestration.campaignsRoot().toString());
        view.put("orchestration", orchestrationView);
        return view;
    }

    /** Change la racine des campagnes (champ vide = retour à la configuration). */
    @PostMapping("/results-root")
    public Map<String, Object> setResultsRoot(@RequestBody Map<String, String> body) {
        try {
            scanService.setResultsRootOverride(body.get("path"));
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        return config();
    }

    /**
     * Dérogations du pilotage (fenêtre Connexion du desktop) : mode,
     * répertoires des scripts/binaires, partition, racine des campagnes.
     * Champs vides = retour à la configuration du backend (.env).
     */
    @PostMapping("/orchestration")
    public Map<String, Object> setOrchestration(@RequestBody Map<String, String> body) {
        orchestration.setOverrides(new fr.mirage.server.orchestration.OrchestrationService.OrchestrationOverrides(
                blankToNull(body.get("mode")),
                blankToNull(body.get("scriptsDir")),
                blankToNull(body.get("binDir")),
                blankToNull(body.get("partition")),
                blankToNull(body.get("campaignsRoot"))));
        return config();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
