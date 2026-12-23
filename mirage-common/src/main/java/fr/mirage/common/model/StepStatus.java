package fr.mirage.common.model;

import java.util.Locale;

/**
 * Statuts observés dans les fichiers {@code status*} et
 * {@code execution-*.json} des campagnes MIRAGE.
 */
public enum StepStatus {

    COMPLETED,
    RUNNING,
    FAILED,
    VALIDATED,
    PENDING,
    UNKNOWN;

    /** Analyse tolérante des valeurs rencontrées sur le cluster. */
    public static StepStatus parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return UNKNOWN;
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "COMPLETED", "COMPLETE", "SUCCESS", "OK", "DONE" -> COMPLETED;
            case "RUNNING", "IN_PROGRESS", "STARTED" -> RUNNING;
            case "FAILED", "ERROR", "FAIL" -> FAILED;
            case "VALIDATED" -> VALIDATED;
            case "PENDING", "QUEUED", "SUBMITTED" -> PENDING;
            default -> UNKNOWN;
        };
    }
}
