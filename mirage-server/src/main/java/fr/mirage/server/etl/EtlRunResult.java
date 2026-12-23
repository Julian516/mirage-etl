package fr.mirage.server.etl;

/**
 * Résultat d'une exécution ETL complète d'une campagne.
 */
public record EtlRunResult(
        String campaignId,
        String profile,
        boolean success,
        int issueCount,
        int failCount,
        String message,
        java.time.OffsetDateTime finishedAt) {

    public static EtlRunResult ok(String campaignId, String profile, int issueCount, int failCount) {
        return new EtlRunResult(campaignId, profile, true, issueCount, failCount, "ETL terminé",
                java.time.OffsetDateTime.now());
    }

    public static EtlRunResult failed(String campaignId, String message) {
        return new EtlRunResult(campaignId, null, false, 0, 0, message, java.time.OffsetDateTime.now());
    }
}
