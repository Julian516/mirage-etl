package fr.mirage.common.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * Télémétrie d'une exécution d'outil — schéma {@code rcng.run.v1} des fichiers
 * {@code metrics.json}, {@code sort-metrics.json} et {@code crack/metrics.json}.
 *
 * <p>Les compteurs et mesures varient selon l'outil ; ils sont conservés sous
 * forme de tables typées (voir le catalogue des données, §2.3) et restent
 * accessibles via {@link #counter(String, long)} / {@link #counter(String, double)}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RunMetrics(
        @JsonProperty("schema") String schema,
        @JsonProperty("tool") String tool,
        @JsonProperty("status") String status,
        @JsonProperty("exit_code") Integer exitCode,
        @JsonProperty("wall_seconds") Double wallSeconds,
        @JsonProperty("cpu_seconds") Double cpuSeconds,
        @JsonProperty("peak_rss_bytes") Long peakRssBytes,
        @JsonProperty("memory_limit_bytes") Long memoryLimitBytes,
        @JsonProperty("threads_requested") Integer threadsRequested,
        @JsonProperty("parameters") Map<String, Object> parameters,
        @JsonProperty("counters") Map<String, Double> counters,
        @JsonProperty("measurements") Map<String, Double> measurements,
        @JsonProperty("throughput") Throughput throughput,
        @JsonProperty("merge") MergeInfo merge) {

    /** Valeur entière d'un compteur, avec repli. */
    public long counter(String name, long fallback) {
        Double value = counters == null ? null : counters.get(name);
        return value == null ? fallback : value.longValue();
    }

    /** Valeur décimale d'un compteur, avec repli. */
    public double counter(String name, double fallback) {
        Double value = counters == null ? null : counters.get(name);
        return value == null ? fallback : value;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Throughput(
            @JsonProperty("unit") String unit,
            @JsonProperty("count") Long count,
            @JsonProperty("per_second") Double perSecond) {
    }

    /** Section {@code merge} présente sur les métriques agrégées du crackage. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MergeInfo(
            @JsonProperty("workers") Integer workers,
            @JsonProperty("rule") String rule) {
    }
}
