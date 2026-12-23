package fr.mirage.common.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;

/**
 * Exécution d'une étape — schéma des fichiers {@code execution-{gen,sort,crack,report}.json}.
 *
 * <p>Les champs {@code finished_utc}, {@code elapsed_seconds} et
 * {@code exit_code} sont absents (null) tant que l'étape est en cours
 * (statut {@code RUNNING}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExecutionRecord(
        @JsonProperty("started_utc") OffsetDateTime startedUtc,
        @JsonProperty("finished_utc") OffsetDateTime finishedUtc,
        @JsonProperty("elapsed_seconds") Double elapsedSeconds,
        @JsonProperty("exit_code") Integer exitCode,
        @JsonProperty("status") String status) {

    /** Interprétation tolérante du statut. */
    public StepStatus stepStatus() {
        return StepStatus.parse(status);
    }
}
