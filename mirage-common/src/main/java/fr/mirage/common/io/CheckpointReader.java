package fr.mirage.common.io;

import fr.mirage.common.model.CrackCheckpoint;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Lecture des fichiers {@code results.csv.state} (format {@code rt-corpus-v1}).
 * La sémantique des compteurs n'étant pas documentée, ils sont conservés
 * à l'identique.
 */
public final class CheckpointReader {

    private CheckpointReader() {
    }

    public static CrackCheckpoint read(Path statePath) throws IOException {
        List<String> lines = Files.readAllLines(statePath);
        if (lines.isEmpty() || !lines.get(0).trim().equals("rt-corpus-v1")) {
            throw new IOException("Fichier .state non conforme : " + statePath);
        }
        String corpusSha256 = lines.size() > 1 ? lines.get(1).trim() : null;
        List<Long> counters = new ArrayList<>();
        List<String> proofs = new ArrayList<>();
        for (int i = 2; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.matches("[0-9 ]+")) {
                for (String token : line.split("\\s+")) {
                    if (!token.isEmpty()) {
                        counters.add(Long.parseLong(token));
                    }
                }
            } else {
                proofs.add(line);
            }
        }
        return new CrackCheckpoint("rt-corpus-v1", corpusSha256, List.copyOf(counters), List.copyOf(proofs));
    }

    public static Optional<CrackCheckpoint> readIfPresent(Path statePath) throws IOException {
        if (!Files.isRegularFile(statePath)) {
            return Optional.empty();
        }
        return Optional.of(read(statePath));
    }
}
