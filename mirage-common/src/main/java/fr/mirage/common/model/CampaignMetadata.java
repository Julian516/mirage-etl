package fr.mirage.common.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;

/**
 * Métadonnées d'une campagne — schéma du fichier {@code metadata.json}
 * (profil rcng-extended).
 *
 * <p>Voir {@code docs/CATALOGUE-DONNEES.md}, §2.1.
 * Les champs inconnus ajoutés par des versions ultérieures du moteur sont
 * ignorés ({@code FAIL_ON_UNKNOWN_PROPERTIES} désactivé) pour préserver la
 * compatibilité ascendante.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CampaignMetadata(
        @JsonProperty("campaign_id") String campaignId,
        @JsonProperty("created_utc") OffsetDateTime createdUtc,
        @JsonProperty("engine") EngineInfo engine,
        @JsonProperty("binaries_sha256") BinariesSha256 binariesSha256,
        @JsonProperty("algorithm") String algorithm,
        @JsonProperty("charset") String charset,
        @JsonProperty("plaintext_min") Integer plaintextMin,
        @JsonProperty("plaintext_max") Integer plaintextMax,
        @JsonProperty("index") Integer index,
        @JsonProperty("space") Long space,
        @JsonProperty("chain_length") Integer chainLength,
        @JsonProperty("chains_per_worker") Long chainsPerWorker,
        @JsonProperty("total_chains") Long totalChains,
        @JsonProperty("threads_per_worker") Integer threadsPerWorker,
        @JsonProperty("workers") Integer workers,
        @JsonProperty("start_chain_rule") String startChainRule,
        @JsonProperty("coverage") Boolean coverage,
        @JsonProperty("time_limit") String timeLimit,
        @JsonProperty("memory_limit_mib") Long memoryLimitMib,
        @JsonProperty("telemetry") TelemetryInfo telemetry,
        @JsonProperty("corpus") CorpusInfo corpus,
        @JsonProperty("crack_mode") String crackMode) {

    /** Versionnage du moteur producteur. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EngineInfo(
            @JsonProperty("git_commit") String gitCommit,
            @JsonProperty("git_branch") String gitBranch) {
    }

    /** Empreintes SHA-256 des binaires utilisés. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BinariesSha256(
            @JsonProperty("rtgen_sha256") String rtgenSha256,
            @JsonProperty("rtsort_sha256") String rtsortSha256,
            @JsonProperty("rcrack_sha256") String rcrackSha256,
            @JsonProperty("rtdump_sha256") String rtdumpSha256) {
    }

    /** Configuration de la télémétrie. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TelemetryInfo(
            @JsonProperty("metrics_json") Boolean metricsJson,
            @JsonProperty("prometheus") Boolean prometheus,
            @JsonProperty("interval_seconds") Integer intervalSeconds) {
    }

    /** Corpus de cibles. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CorpusInfo(
            @JsonProperty("path") String path,
            @JsonProperty("sha256") String sha256,
            @JsonProperty("rows") Long rows) {
    }
}
