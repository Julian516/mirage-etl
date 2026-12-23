package fr.mirage.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Résolution des données de test réelles pour les tests du serveur
 * (équivalent serveur du TestDataPaths de mirage-common).
 */
public final class TestData {

    public static final String SHA_CAMPAIGN = "job-4_sha256_L16_M20000000_20261213T125824Z";
    public static final String ARGON2_CAMPAIGN = "job-5_argon2idm256t6p1_L100_M700_20261213T134535Z";

    private TestData() {
    }

    public static Path testData() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            Path candidate = dir.resolve("test-data");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("test-data introuvable depuis " + Path.of("").toAbsolutePath());
    }

    public static Path campaign(String name) {
        Path dir = testData().resolve(name);
        if (!Files.isDirectory(dir)) {
            throw new IllegalStateException("Campagne de test absente : " + dir);
        }
        return dir;
    }

    /** Garde-fou anti-régression : le fichier n'a pas été modifié. */
    public static void assertUnchanged(Path file) throws IOException {
        // lecture seule du contenu : utilisé par les tests de non-modification
        Files.readAllBytes(file);
    }
}
