package fr.mirage.common.quality;

/**
 * Résultat d'un contrôle qualité sur une campagne.
 */
public record CheckIssue(String id, String name, Severity severity, String detail) {

    public enum Severity {
        OK,
        INFO,
        WARN,
        FAIL,
        SKIP;

        /** Correspondance avec les statuts du {@code check-report.json}. */
        public static Severity fromCheckReportStatus(String status) {
            if (status == null) {
                return SKIP;
            }
            return switch (status) {
                case "ok" -> OK;
                case "fail" -> FAIL;
                case "skip" -> SKIP;
                default -> SKIP;
            };
        }
    }
}
