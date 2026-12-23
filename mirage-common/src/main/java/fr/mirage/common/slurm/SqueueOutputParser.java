package fr.mirage.common.slurm;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Analyse de la sortie de {@code squeue -h -j <ids> -o "%i|%T"} :
 * une ligne {@code <id>|<état>} par job encore dans la file.
 */
public final class SqueueOutputParser {

    private SqueueOutputParser() {
    }

    /** Restitue l'état par identifiant de job (jobs absents si terminés). */
    public static Map<Long, String> parse(String output) {
        Map<Long, String> states = new LinkedHashMap<>();
        if (output == null || output.isBlank()) {
            return states;
        }
        for (String line : output.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("JOBID")) {
                continue;
            }
            int separator = trimmed.indexOf('|');
            if (separator < 0) {
                continue;
            }
            try {
                long jobId = Long.parseLong(trimmed.substring(0, separator).trim());
                states.put(jobId, trimmed.substring(separator + 1).trim());
            } catch (NumberFormatException ignored) {
                // ligne inattendue (en-têtes localisés, etc.)
            }
        }
        return states;
    }
}
