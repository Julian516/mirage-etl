package fr.mirage.server.web;

import fr.mirage.server.slurm.SlurmService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * API REST de l'intégration Slurm : suivi des jobs d'une campagne et
 * soumission de nouvelles étapes (désactivée par défaut).
 */
@RestController
public class SlurmController {

    private final SlurmService slurmService;

    public SlurmController(SlurmService slurmService) {
        this.slurmService = slurmService;
    }

    /** Jobs Slurm de la campagne, enrichis de l'état en direct si disponible. */
    @GetMapping("/api/campaigns/{campaignId}/slurm")
    public Map<String, Object> slurm(@PathVariable String campaignId) {
        try {
            SlurmService.SlurmReport report = slurmService.report(campaignId);
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("campaignId", campaignId);
            view.put("live", report.live());
            view.put("message", report.message());
            view.put("jobs", report.jobs());
            return view;
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }

    /** Soumet une nouvelle étape (gen, sort, crack ou report) pour la campagne. */
    @PostMapping("/api/campaigns/{campaignId}/slurm/submit/{step}")
    public Map<String, Object> submit(@PathVariable String campaignId, @PathVariable String step) {
        try {
            long jobId = slurmService.submit(campaignId, step);
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("campaignId", campaignId);
            view.put("step", step);
            view.put("jobId", jobId);
            view.put("message", "Job Slurm " + jobId + " soumis pour l'étape " + step);
            return view;
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }
}
