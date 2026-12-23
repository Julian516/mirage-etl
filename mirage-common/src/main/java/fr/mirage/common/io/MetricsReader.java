package fr.mirage.common.io;

import fr.mirage.common.model.RunMetrics;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Lecture des fichiers de télémétrie {@code rcng.run.v1}
 * ({@code metrics.json}, {@code sort-metrics.json}, {@code crack/metrics.json}).
 */
public final class MetricsReader {

    private MetricsReader() {
    }

    public static RunMetrics read(Path metricsPath) throws IOException {
        return JsonSupport.read(metricsPath, RunMetrics.class);
    }

    public static Optional<RunMetrics> readIfPresent(Path metricsPath) throws IOException {
        if (!Files.isRegularFile(metricsPath)) {
            return Optional.empty();
        }
        return Optional.of(read(metricsPath));
    }
}
