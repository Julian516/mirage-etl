package fr.mirage.server.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration du pilotage des campagnes (préfixe {@code mira-ge.orchestration}).
 *
 * <p>Deux modes :
 * <ul>
 *   <li>{@code simulation} (défaut, développement) : les soumissions créent
 *       la campagne et des identifiants de jobs fictifs, sans Slurm ;</li>
 *   <li>{@code slurm} (cluster) : exécute les scripts réels de
 *       {@code scripts/} (submit-rainbow.sh, submit-rsort.sh,
 *       submit-rcrack.sh, submit-report.sh) avec l'environnement MIRAGE_*.</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "mirage.orchestration")
public record OrchestrationProperties(
        /** Mode : simulation | slurm. */
        @DefaultValue("simulation") String mode,
        /** Répertoire des campagnes (vide = {racine des résultats}/campaigns). */
        @DefaultValue("") String campaignsRoot,
        /** Répertoire des scripts MIRAGE (submit-*.sh, lib-mirage.sh). */
        @DefaultValue("") String scriptsDir,
        /** Répertoire des binaires du moteur (rtgen, rtsort, rcrack…). */
        @DefaultValue("") String binDir,
        /** Budget mémoire du moteur (Mio). */
        @DefaultValue("5120") long memoryLimitMib,
        /** Limite de temps Slurm (format Slurm, ex. 00:30:00). */
        @DefaultValue("00:30:00") String timeLimit,
        /** Partition Slurm. */
        @DefaultValue("compute") String partition,
        /** Mémoire Slurm par nœud (ex. 6G). */
        @DefaultValue("6G") String slurmMem,
        /** Nombre maximal de workers. */
        @DefaultValue("7") int maxWorkers,
        /** Nombre maximal de threads par worker. */
        @DefaultValue("4") int maxThreads,
        /** Instantané Prometheus par worker (0/1). */
        @DefaultValue("0") int prometheus,
        /** Intervalle de publication des métriques (s). */
        @DefaultValue("5") int metricsInterval,
        /** Délai maximal d'une commande (s). */
        @DefaultValue("60") long timeoutSeconds,
        /** Script de génération du profil rainbow (Rust) — à qualifier. */
        @DefaultValue("") String rainbowGenScript) {

    /** Le mode courant est-il la simulation ? */
    public boolean simulation() {
        return !"slurm".equalsIgnoreCase(mode);
    }
}
