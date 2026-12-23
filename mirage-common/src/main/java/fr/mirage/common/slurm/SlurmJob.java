package fr.mirage.common.slurm;

/**
 * Un job Slurm d'une campagne (génération, tri, crackage ou rapport).
 *
 * <p>Les champs {@code state}, {@code elapsedSeconds} et {@code exitCode}
 * sont renseignés par l'interrogation en direct du cluster
 * ({@code squeue}/{@code sacct}) ; ils restent {@code null} tant que seul
 * l'enregistrement des fichiers de campagne est disponible.
 */
public record SlurmJob(
        String step,
        long jobId,
        boolean primary,
        String outFile,
        String errFile,
        String state,
        Double elapsedSeconds,
        Integer exitCode,
        boolean live) {

    public static SlurmJob fromFiles(String step, long jobId, boolean primary, String outFile, String errFile) {
        return new SlurmJob(step, jobId, primary, outFile, errFile, null, null, null, false);
    }

    /** Copie enrichie avec l'état renvoyé par squeue/sacct. */
    public SlurmJob withLiveState(String newState, Double newElapsed, Integer newExitCode) {
        return new SlurmJob(step, jobId, primary, outFile, errFile, newState, newElapsed, newExitCode, true);
    }
}
