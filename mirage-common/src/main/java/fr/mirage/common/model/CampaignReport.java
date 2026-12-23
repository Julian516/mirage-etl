package fr.mirage.common.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Rapport de campagne — schéma {@code mirage.campaign-report.v1} du fichier
 * {@code report/campaign-report.json}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CampaignReport(
        @JsonProperty("schema") String schema,
        @JsonProperty("campaign_id") String campaignId,
        @JsonProperty("checked_utc") OffsetDateTime checkedUtc,
        @JsonProperty("engine") CampaignMetadata.EngineInfo engine,
        @JsonProperty("binaries_sha256") CampaignMetadata.BinariesSha256 binariesSha256,
        @JsonProperty("steps") Map<String, StepReport> steps,
        @JsonProperty("aggregates") Aggregates aggregates) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record StepReport(
            @JsonProperty("status") String status,
            @JsonProperty("exit_code") Integer exitCode,
            @JsonProperty("elapsed_seconds") Double elapsedSeconds) {
    }

    /** Synthèse numérique de la campagne. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Aggregates(
            @JsonProperty("workers") Integer workers,
            @JsonProperty("chains_per_worker") Long chainsPerWorker,
            @JsonProperty("total_chains") Long totalChains,
            @JsonProperty("chain_length") Integer chainLength,
            @JsonProperty("space") Long space,
            @JsonProperty("targets_total") Long targetsTotal,
            @JsonProperty("targets_found") Long targetsFound,
            @JsonProperty("targets_found_pct") Double targetsFoundPct,
            @JsonProperty("false_alarms") Long falseAlarms,
            @JsonProperty("crack_wall_seconds") Double crackWallSeconds,
            @JsonProperty("crack_peak_rss_bytes") Long crackPeakRssBytes) {
    }
}
