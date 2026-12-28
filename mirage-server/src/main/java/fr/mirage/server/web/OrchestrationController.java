package fr.mirage.server.web;

import fr.mirage.server.orchestration.OrchestrationService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API REST du pilotage des campagnes : création d'une campagne et
 * soumission des étapes (génération, tri, crackage, rapport).
 */
@RestController
@RequestMapping("/api/orchestration")
public class OrchestrationController {

    private final OrchestrationService orchestration;

    public OrchestrationController(OrchestrationService orchestration) {
        this.orchestration = orchestration;
    }

    /** Mode courant et répertoire des campagnes pilotées. */
    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("mode", orchestration.simulation() ? "simulation" : "slurm");
        view.put("campaignsRoot", orchestration.campaignsRoot().toString());
        return view;
    }

    /** Crée une campagne et soumet la génération. */
    @PostMapping("/generate")
    public OrchestrationService.StepResult generate(@RequestBody OrchestrationService.CampaignRequest request) {
        try {
            return orchestration.generate(request);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger(OrchestrationController.class)
                    .warn("Génération refusée : {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    /** Soumet le tri. */
    @PostMapping("/{campaignId}/sort")
    public OrchestrationService.StepResult sort(@PathVariable String campaignId,
                                                @RequestBody(required = false) Map<String, Object> body) {
        Integer threads = integer(body, "threads");
        String timeLimit = string(body, "timeLimit");
        try {
            return orchestration.sort(campaignId, threads, timeLimit);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger(OrchestrationController.class)
                    .warn("Tri refusé : {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    /** Soumet le crackage. */
    @PostMapping("/{campaignId}/crack")
    public OrchestrationService.StepResult crack(@PathVariable String campaignId,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        String corpus = body == null ? null : String.valueOf(body.getOrDefault("corpusPath", ""));
        Integer threads = integer(body, "threads");
        String timeLimit = string(body, "timeLimit");
        try {
            return orchestration.crack(campaignId, corpus, threads, timeLimit);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger(OrchestrationController.class)
                    .warn("Crackage refusé : {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    /** Nettoyage des sorties du crackage (resoumission propre). */
    @PostMapping("/{campaignId}/clean")
    public Map<String, Object> clean(@PathVariable String campaignId) {
        try {
            List<String> deleted = orchestration.clean(campaignId);
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("campaignId", campaignId);
            view.put("deleted", deleted);
            view.put("message", deleted.isEmpty()
                    ? "Rien à nettoyer (aucune sortie de crackage)"
                    : deleted.size() + " fichier(s) supprimé(s)");
            return view;
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger(OrchestrationController.class)
                    .warn("Nettoyage impossible : {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    /** Exécute le rapport (finalisation). Le statut INVALID est un résultat
     * métier : la réponse reste 200, le statut est dans le message. */
    @PostMapping("/{campaignId}/report")
    public OrchestrationService.StepResult report(@PathVariable String campaignId) {
        try {
            return orchestration.report(campaignId);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger(OrchestrationController.class)
                    .warn("Rapport impossible : {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    private static Integer integer(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) {
            return null;
        }
        try {
            return Integer.parseInt(String.valueOf(body.get(key)));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String string(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) {
            return null;
        }
        String value = String.valueOf(body.get(key)).trim();
        return value.isBlank() ? null : value;
    }
}
