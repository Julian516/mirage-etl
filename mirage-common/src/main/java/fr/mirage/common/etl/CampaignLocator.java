package fr.mirage.common.etl;

import fr.mirage.common.profile.ProfileDetector;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Localise les répertoires de campagne sous la racine des résultats.
 *
 * <p>Une campagne est un répertoire qui :
 * <ul>
 *   <li>contient un {@code metadata.json} ;</li>
 *   <li>est reconnu par {@link ProfileDetector} (rcng-extended ou rainbow),
 *       ou contient au moins une table {@code *.rt} dans un sous-répertoire
 *       {@code worker-*}.</li>
 * </ul>
 * Ce critère exclut volontairement les anciennes données fictives
 * ({@code test-data/results/job-123}) et les répertoires utilitaires.
 */
public final class CampaignLocator {

    private CampaignLocator() {
    }

    public static boolean isCampaign(Path dir) {
        if (!Files.isDirectory(dir) || !Files.isRegularFile(dir.resolve("metadata.json"))) {
            return false;
        }
        if (ProfileDetector.detect(dir) != fr.mirage.common.profile.CampaignProfile.UNKNOWN) {
            return true;
        }
        return containsRainbowTable(dir);
    }

    /** Recherche des campagnes jusqu'à {@code maxDepth} niveaux sous {@code root}. */
    public static List<Path> findCampaigns(Path root, int maxDepth) throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.walk(root, Math.max(1, maxDepth))) {
            return stream
                    .filter(Files::isDirectory)
                    .filter(CampaignLocator::isCampaign)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        }
    }

    private static boolean containsRainbowTable(Path dir) {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
            for (Path entry : entries) {
                if (!Files.isDirectory(entry)) {
                    continue;
                }
                String name = entry.getFileName().toString();
                if (!name.startsWith("worker-") && !name.equals("crack") && !name.equals("sorted-")) {
                    continue;
                }
                if (containsFileWithExtension(entry, ".rt")) {
                    return true;
                }
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    private static boolean containsFileWithExtension(Path dir, String suffix) {
        try (Stream<Path> stream = Files.walk(dir, 3)) {
            return stream.anyMatch(path -> Files.isRegularFile(path)
                    && path.getFileName().toString().endsWith(suffix));
        } catch (IOException e) {
            return false;
        }
    }
}
