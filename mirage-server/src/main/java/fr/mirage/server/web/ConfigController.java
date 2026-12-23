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

    public ConfigController(CampaignScanService scanService, MirageProperties properties) {
        this.scanService = scanService;
        this.properties = properties;
    }

    @GetMapping
    public Map<String, Object> config() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("resultsRoot", scanService.effectiveResultsRoot().toString());
        view.put("defaultResultsRoot", properties.resultsRoot().toString());
        view.put("workspace", properties.workspace().toString());
        view.put("clickhouseEnabled", properties.etl().clickhouseEnabled());
        view.put("postgresEnabled", properties.etl().postgresEnabled());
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
}
