package fr.mirage.common.slurm;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Analyse de la sortie de {@code sacct -n -P -o JobID,State,Elapsed,ExitCode -j <ids>} :
 * une ligne {@code <id>|<état>|<durée>|<code>} par job et sous-étape
 * ({@code 197}, {@code 197.batch}, {@code 197.0}…). Seule l'entrée de base
 * est retenue.
 */
public final class SacctOutputParser {

    private SacctOutputParser() {
    }

    /** État d'un job renvoyé par sacct. */
    public record SacctEntry(String state, Double elapsedSeconds, Integer exitCode) {
    }

    public static Map<Long, SacctEntry> parse(String output) {
        Map<Long, SacctEntry> entries = new LinkedHashMap<>();
        if (output == null || output.isBlank()) {
            return entries;
        }
        for (String line : output.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String[] columns = trimmed.split("\\|", -1);
            if (columns.length < 2) {
                continue;
            }
            String rawJobId = columns[0].trim();
            int dot = rawJobId.indexOf('.');
            if (dot >= 0) {
                // sous-étapes (.batch, .0) : ignorées, l'entrée de base suffit
                continue;
            }
            try {
                long jobId = Long.parseLong(rawJobId);
                String state = columns.length > 1 ? columns[1].trim() : null;
                Double elapsed = columns.length > 2 ? parseElapsed(columns[2].trim()) : null;
                Integer exitCode = null;
                if (columns.length > 3) {
                    String rawCode = columns[3].trim();
                    int colon = rawCode.indexOf(':');
                    try {
                        exitCode = Integer.parseInt(colon >= 0 ? rawCode.substring(0, colon) : rawCode);
                    } catch (NumberFormatException ignored) {
                        // code absent
                    }
                }
                entries.put(jobId, new SacctEntry(state, elapsed, exitCode));
            } catch (NumberFormatException ignored) {
                // ligne inattendue
            }
        }
        return entries;
    }

    /**
     * Convertit une durée Slurm ({@code MM:SS}, {@code HH:MM:SS} ou
     * {@code J-HH:MM:SS}) en secondes.
     */
    public static Double parseElapsed(String elapsed) {
        if (elapsed == null || elapsed.isBlank()) {
            return null;
        }
        String[] dayPart = elapsed.split("-", 2);
        long days = 0;
        String time = elapsed;
        if (dayPart.length == 2) {
            try {
                days = Long.parseLong(dayPart[0]);
            } catch (NumberFormatException e) {
                return null;
            }
            time = dayPart[1];
        }
        String[] parts = time.split(":");
        try {
            long seconds;
            if (parts.length == 3) {
                seconds = Long.parseLong(parts[0]) * 3600 + Long.parseLong(parts[1]) * 60 + Long.parseLong(parts[2]);
            } else if (parts.length == 2) {
                seconds = Long.parseLong(parts[0]) * 60 + Long.parseLong(parts[1]);
            } else if (parts.length == 1) {
                seconds = Long.parseLong(parts[0]);
            } else {
                return null;
            }
            return (double) (days * 86400 + seconds);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
