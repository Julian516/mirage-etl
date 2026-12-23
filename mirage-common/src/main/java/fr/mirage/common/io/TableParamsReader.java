package fr.mirage.common.io;

import fr.mirage.common.model.TableParams;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Lecture des fichiers {@code *.rt.params} (format {@code rcng-params-v1}).
 */
public final class TableParamsReader {

    private TableParamsReader() {
    }

    public static TableParams read(Path paramsPath) throws IOException {
        List<String> lines = Files.readAllLines(paramsPath);
        if (lines.isEmpty() || !lines.get(0).trim().equals("rcng-params-v1")) {
            throw new IOException("Fichier .params non conforme : " + paramsPath);
        }
        long start = -1;
        String charsetFingerprint = null;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("start=")) {
                start = Long.parseLong(trimmed.substring("start=".length()));
            } else if (trimmed.startsWith("charset=")) {
                charsetFingerprint = trimmed.substring("charset=".length());
            }
        }
        return new TableParams("rcng-params-v1", start, charsetFingerprint);
    }

    public static Optional<TableParams> readIfPresent(Path paramsPath) throws IOException {
        if (!Files.isRegularFile(paramsPath)) {
            return Optional.empty();
        }
        return Optional.of(read(paramsPath));
    }
}
