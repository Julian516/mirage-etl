package fr.mirage.common.io;

import fr.mirage.common.model.StepStatus;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Lecture des fichiers de statut : {@code status} (campagne) et
 * {@code status-{gen,sort,crack,report}} (étapes). Contenu : un jeton unique.
 */
public final class StatusReader {

    private StatusReader() {
    }

    /** {@code name} vide désigne le fichier {@code status} global. */
    public static Optional<StepStatus> read(Path campaignDir, String name) throws IOException {
        Path file = campaignDir.resolve(name == null || name.isBlank() ? "status" : "status-" + name);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        return Optional.of(StepStatus.parse(Files.readString(file)));
    }

    /** Valeur brute du jeton (sans interprétation), si le fichier existe. */
    public static Optional<String> readRaw(Path campaignDir, String name) throws IOException {
        Path file = campaignDir.resolve(name == null || name.isBlank() ? "status" : "status-" + name);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        return Optional.of(Files.readString(file).trim());
    }
}
