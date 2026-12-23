package fr.mirage.common.etl;

import fr.mirage.common.model.CampaignScan.CrackResultsSummary;
import fr.mirage.common.model.CrackResult;
import fr.mirage.common.model.CrackResult.CrackStatus;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Consolidation des résultats de crackage des workers.
 *
 * <p>Règle appliquée par le moteur MIRAGE et vérifiée dans les campagnes de
 * test : union « found gagne » — une ligne du corpus est {@code found} dès
 * qu'au moins un worker l'a retrouvée, {@code missing} sinon.
 *
 * <p>La fusion est réalisée en flux (une ligne à la fois) : les fichiers
 * d'entrée peuvent contenir des centaines de milliers de lignes chacun.
 */
public final class CrackResultsMerger {

    public static final String RULE_FOUND_WINS = "found-wins";

    private CrackResultsMerger() {
    }

    /** Fusionne plusieurs {@code results.csv} de workers dans un fichier consolidé. */
    public static CrackResultsSummary merge(List<Path> workerCsvs, Path output) throws IOException {
        if (workerCsvs.isEmpty()) {
            throw new IllegalArgumentException("Aucun results.csv de worker à fusionner");
        }
        List<LineCursor> cursors = openCursors(workerCsvs);
        try {
            Files.createDirectories(output.getParent());
            try (BufferedWriter writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
                writer.write("row,status");
                writer.newLine();
                return consumeRows(cursors, (row, status) -> {
                    writer.write(row + "," + status);
                    writer.newLine();
                });
            }
        } finally {
            closeCursors(cursors);
        }
    }

    /**
     * Calcule la consolidation « found gagne » sans écrire de fichier
     * (utilisé par la lecture d'une campagne, l'API et les contrôles).
     */
    public static CrackResultsSummary mergeSummary(List<Path> workerCsvs) throws IOException {
        if (workerCsvs.isEmpty()) {
            throw new IllegalArgumentException("Aucun results.csv de worker à fusionner");
        }
        List<LineCursor> cursors = openCursors(workerCsvs);
        try {
            return consumeRows(cursors, (row, status) -> {
            });
        } finally {
            closeCursors(cursors);
        }
    }

    private static List<LineCursor> openCursors(List<Path> workerCsvs) throws IOException {
        List<LineCursor> cursors = new ArrayList<>(workerCsvs.size());
        for (Path csv : workerCsvs) {
            cursors.add(new LineCursor(csv));
        }
        return cursors;
    }

    private static void closeCursors(List<LineCursor> cursors) {
        for (LineCursor cursor : cursors) {
            cursor.close();
        }
    }

    /** Parcourt les lignes alignées des workers et applique la règle « found gagne ». */
    private static CrackResultsSummary consumeRows(List<LineCursor> cursors, RowConsumer consumer) throws IOException {
        long rows = 0;
        long found = 0;
        long missing = 0;
        while (true) {
            int expectedRow = -1;
            boolean anyFound = false;
            boolean anyLine = false;
            for (LineCursor cursor : cursors) {
                CrackResult result = cursor.next();
                if (result == null) {
                    continue;
                }
                anyLine = true;
                if (expectedRow == -1) {
                    expectedRow = result.row();
                } else if (result.row() != expectedRow) {
                    throw new IOException("Lignes désalignées entre workers : ligne " + result.row()
                            + " attendue " + expectedRow + " dans " + cursor.path());
                }
                if (result.status() == CrackStatus.FOUND) {
                    anyFound = true;
                }
            }
            if (!anyLine) {
                break;
            }
            rows++;
            String mergedStatus = anyFound ? "found" : "missing";
            consumer.accept(expectedRow, mergedStatus);
            if (anyFound) {
                found++;
            } else {
                missing++;
            }
        }
        return new CrackResultsSummary(rows, found, missing);
    }

    @FunctionalInterface
    private interface RowConsumer {
        void accept(int row, String mergedStatus) throws IOException;
    }

    /** Curseur séquentiel sur un {@code results.csv}. */
    private static final class LineCursor {
        private final Path path;
        private final BufferedReader reader;
        private String pending;

        LineCursor(Path csv) throws IOException {
            this.path = csv;
            this.reader = Files.newBufferedReader(csv, StandardCharsets.UTF_8);
            String header = reader.readLine();
            if (header == null || !header.trim().startsWith("row")) {
                close();
                throw new IOException("En-tête de CSV invalide dans " + csv);
            }
            this.pending = nextNonEmptyLine();
        }

        Path path() {
            return path;
        }

        /** Ligne suivante, ou {@code null} en fin de fichier. */
        CrackResult next() throws IOException {
            if (pending == null) {
                return null;
            }
            String line = pending;
            pending = nextNonEmptyLine();
            int comma = line.indexOf(',');
            if (comma < 0) {
                throw new IOException("Ligne de CSV sans virgule dans " + path + " : " + line);
            }
            int row = Integer.parseInt(line.substring(0, comma).trim());
            CrackStatus status = CrackStatus.parse(line.substring(comma + 1).trim());
            return new CrackResult(row, status);
        }

        private String nextNonEmptyLine() throws IOException {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) {
                    return trimmed;
                }
            }
            return null;
        }

        void close() {
            try {
                reader.close();
            } catch (IOException ignored) {
                // fermeture silencieuse
            }
        }
    }
}
