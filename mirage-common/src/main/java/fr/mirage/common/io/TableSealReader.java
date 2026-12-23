package fr.mirage.common.io;

import fr.mirage.common.model.TableSeal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Lecture des fichiers {@code *.rt.integrity} (format {@code rt-seal-v2}).
 */
public final class TableSealReader {

    private TableSealReader() {
    }

    public static TableSeal read(Path integrityPath) throws IOException {
        List<String> lines = Files.readAllLines(integrityPath);
        if (lines.size() < 2 || !lines.get(0).trim().equals("rt-seal-v2")) {
            throw new IOException("Fichier .integrity non conforme : " + integrityPath);
        }
        String sealHash = lines.get(1).trim();
        String descriptor = null;
        String charsetFingerprint = null;
        List<String> proofs = new ArrayList<>();
        boolean inProofs = false;
        for (int i = 2; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.startsWith("descriptor=")) {
                descriptor = line.substring("descriptor=".length());
            } else if (line.startsWith("charset=")) {
                charsetFingerprint = line.substring("charset=".length());
            } else if (line.equals("-")) {
                inProofs = true;
            } else if (inProofs && !line.isEmpty()) {
                proofs.add(line);
            }
        }
        return new TableSeal("rt-seal-v2", sealHash, descriptor, charsetFingerprint, List.copyOf(proofs));
    }

    public static Optional<TableSeal> readIfPresent(Path integrityPath) throws IOException {
        if (!Files.isRegularFile(integrityPath)) {
            return Optional.empty();
        }
        return Optional.of(read(integrityPath));
    }
}
