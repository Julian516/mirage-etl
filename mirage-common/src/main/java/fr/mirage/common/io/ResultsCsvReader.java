package fr.mirage.common.io;

import fr.mirage.common.model.CampaignScan.CrackResultsSummary;
import fr.mirage.common.model.CrackResult;
import fr.mirage.common.model.CrackResult.CrackStatus;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Lecture en flux des fichiers {@code results.csv} (format {@code row,status}).
 *
 * <p>Ces fichiers atteignent plusieurs centaines de milliers de lignes
 * (100 000 lignes par worker dans les campagnes de test) : la lecture est
 * donc volontairement séquentielle, sans chargement en mémoire.
 */
public final class ResultsCsvReader {

    public static final String HEADER = "row,status";

    private ResultsCsvReader() {
    }

    /**
     * Compte les statuts d'un {@code results.csv} sans le charger en mémoire.
     */
    public static CrackResultsSummary summarize(Path csv) throws IOException {
        long rows = 0;
        long found = 0;
        long missing = 0;
        try (BufferedReader reader = Files.newBufferedReader(csv, StandardCharsets.UTF_8)) {
            requireHeader(reader, csv);
            String line;
            while ((line = reader.readLine()) != null) {
                CrackResult result = parseLine(line);
                if (result == null) {
                    continue;
                }
                rows++;
                if (result.status() == CrackStatus.FOUND) {
                    found++;
                } else if (result.status() == CrackStatus.MISSING) {
                    missing++;
                }
            }
        }
        return new CrackResultsSummary(rows, found, missing);
    }

    /**
     * Parcourt les lignes du CSV (le flux doit être fermé par l'appelant,
     * par exemple avec {@code try (stream)}).
     */
    public static Stream<CrackResult> stream(Path csv) throws IOException {
        BufferedReader reader = Files.newBufferedReader(csv, StandardCharsets.UTF_8);
        String header = reader.readLine();
        if (!isHeader(header)) {
            reader.close();
            throw new IOException("En-tête de CSV invalide dans " + csv + " (attendu : " + HEADER + ")");
        }
        return reader.lines()
                .map(ResultsCsvReader::parseLine)
                .filter(java.util.Objects::nonNull)
                .onClose(() -> {
                    try {
                        reader.close();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
    }

    private static void requireHeader(BufferedReader reader, Path csv) throws IOException {
        String header = reader.readLine();
        if (!isHeader(header)) {
            throw new IOException("En-tête de CSV invalide dans " + csv + " (attendu : " + HEADER + ")");
        }
    }

    private static boolean isHeader(String line) {
        return line != null && line.trim().startsWith("row");
    }

    /** Analyse une ligne {@code row,status} ; {@code null} si ligne vide. */
    private static CrackResult parseLine(String line) {
        if (line == null) {
            return null;
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        int comma = trimmed.indexOf(',');
        if (comma < 0) {
            throw new UncheckedIOException(new IOException("Ligne de CSV sans virgule : " + trimmed));
        }
        int row = Integer.parseInt(trimmed.substring(0, comma).trim());
        CrackStatus status = CrackStatus.parse(trimmed.substring(comma + 1));
        return new CrackResult(row, status);
    }
}
