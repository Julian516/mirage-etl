package fr.mirage.server.web;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * État de santé de l'application et de ses dépendances (PostgreSQL,
 * ClickHouse, racine des résultats).
 */
@RestController
@RequestMapping("/api")
public class SystemController {

    private final JdbcTemplate jdbc;
    private final fr.mirage.server.storage.ClickHouseStore clickHouseStore;
    private final fr.mirage.server.etl.CampaignScanService scanService;

    public SystemController(JdbcTemplate jdbc, fr.mirage.server.storage.ClickHouseStore clickHouseStore,
                            fr.mirage.server.etl.CampaignScanService scanService) {
        this.jdbc = jdbc;
        this.clickHouseStore = clickHouseStore;
        this.scanService = scanService;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("status", "UP");
        view.put("time", OffsetDateTime.now());
        view.put("resultsRoot", scanService.effectiveResultsRoot().toString());
        view.put("postgres", probePostgres() ? "UP" : "DOWN");
        view.put("clickhouse", clickHouseStore.isEnabled() ? (probeClickHouse() ? "UP" : "DOWN") : "DISABLED");
        return view;
    }

    private boolean probePostgres() {
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean probeClickHouse() {
        if (!clickHouseStore.isEnabled()) {
            return true;
        }
        try {
            clickHouseStore.probe();
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
