package fr.mirage.common.io;

import fr.mirage.common.model.Argon2TableConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Lecture des fichiers {@code *.rt.argon2} (format {@code RCNG_ARGON2ID_V1},
 * profil argon2 uniquement).
 */
public final class Argon2ConfigReader {

    private Argon2ConfigReader() {
    }

    public static Argon2TableConfig read(Path argon2Path) throws IOException {
        Map<String, String> values = new HashMap<>();
        String magic = null;
        for (String line : Files.readAllLines(argon2Path)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (!trimmed.contains("=")) {
                magic = trimmed;
                continue;
            }
            int eq = trimmed.indexOf('=');
            values.put(trimmed.substring(0, eq).trim(), trimmed.substring(eq + 1).trim());
        }
        if (magic == null || !magic.startsWith("RCNG_ARGON2")) {
            throw new IOException("Fichier .rt.argon2 non conforme : " + argon2Path);
        }
        return new Argon2TableConfig(
                magic,
                values.get("algorithm"),
                Long.parseLong(values.getOrDefault("m_kib", "0")),
                Integer.parseInt(values.getOrDefault("t", "0")),
                Integer.parseInt(values.getOrDefault("p", "0")),
                Integer.parseInt(values.getOrDefault("version", "0")),
                values.get("salt"),
                Integer.parseInt(values.getOrDefault("digest_bytes", "0")));
    }

    public static Optional<Argon2TableConfig> readIfPresent(Path argon2Path) throws IOException {
        if (!Files.isRegularFile(argon2Path)) {
            return Optional.empty();
        }
        return Optional.of(read(argon2Path));
    }
}
