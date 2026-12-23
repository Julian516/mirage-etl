package fr.mirage.common.io;

import fr.mirage.common.model.ExecutionRecord;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Lecture des fichiers {@code execution-{gen,sort,crack,report}.json}.
 */
public final class ExecutionReader {

    private ExecutionReader() {
    }

    /** Étapes documentées par le moteur rcng-extended. */
    public static final String[] STEPS = {"gen", "sort", "crack", "report"};

    /**
     * Lit l'exécution d'une étape ({@code null} si le fichier n'existe pas,
     * par exemple pour une campagne interrompue avant cette étape).
     */
    public static ExecutionRecord read(Path campaignDir, String step) throws IOException {
        Path file = campaignDir.resolve("execution-" + step + ".json");
        if (!Files.isRegularFile(file)) {
            return null;
        }
        return JsonSupport.read(file, ExecutionRecord.class);
    }

    public static Optional<ExecutionRecord> readIfPresent(Path campaignDir, String step) throws IOException {
        return Optional.ofNullable(read(campaignDir, step));
    }
}
