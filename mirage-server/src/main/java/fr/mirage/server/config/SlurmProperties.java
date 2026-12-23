package fr.mirage.server.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration de l'intégration Slurm (préfixe {@code mira-ge.slurm}).
 *
 * <p>Sur le master du cluster, les commandes {@code squeue}/{@code sacct}
 * sont disponibles en lecture (suivi) ; la soumission ({@code sbatch}) est
 * désactivée par défaut — elle ne s'active qu'avec un script de soumission
 * explicitement configuré.
 */
@ConfigurationProperties(prefix = "mirage.slurm")
public record SlurmProperties(
        /** Interrogation en direct de squeue/sacct activée. */
        @DefaultValue("true") boolean enabled,
        /** Soumission de nouvelles étapes autorisée. */
        @DefaultValue("false") boolean submitEnabled,
        /** Chemin de la commande squeue. */
        @DefaultValue("squeue") String squeueCommand,
        /** Chemin de la commande sacct. */
        @DefaultValue("sacct") String sacctCommand,
        /** Chemin de la commande sbatch. */
        @DefaultValue("sbatch") String sbatchCommand,
        /** Script de soumission (reçoit l'étape et l'identifiant de campagne). */
        @DefaultValue("") String submitScript,
        /** Délai maximal d'une commande Slurm (secondes). */
        @DefaultValue("5") long timeoutSeconds) {
}
