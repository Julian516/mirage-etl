package fr.mirage.common.model;

import java.util.Locale;

/**
 * Résultat d'une ligne de corpus — format {@code row,status} des fichiers
 * {@code results.csv} (workers et consolidation).
 */
public record CrackResult(int row, CrackStatus status) {

    public boolean found() {
        return status == CrackStatus.FOUND;
    }

    public enum CrackStatus {
        FOUND,
        MISSING,
        UNKNOWN;

        public static CrackStatus parse(String raw) {
            if (raw == null) {
                return UNKNOWN;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "found" -> FOUND;
                case "missing" -> MISSING;
                default -> UNKNOWN;
            };
        }
    }
}
