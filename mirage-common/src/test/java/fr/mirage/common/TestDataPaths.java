package fr.mirage.common;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Résolution des données de test réelles du dépôt ({@code test-data/}).
 * Les tests s'exécutent depuis n'importe quel module : on remonte jusqu'au
 * {@code pom.xml} du projet racine {@code mirage-etl}.
 */
public final class TestDataPaths {

    private TestDataPaths() {
    }

    public static final String SHA_CAMPAIGN = "job-4_sha256_L16_M20000000_20261213T125824Z";
    public static final String ARGON2_CAMPAIGN = "job-5_argon2idm256t6p1_L100_M700_20261213T134535Z";

    public static Path repoRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            Path pom = dir.resolve("pom.xml");
            if (Files.isRegularFile(pom) && containsMirageEtl(pom)) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("Racine du dépôt mirage-etl introuvable depuis " + Path.of("").toAbsolutePath());
    }

    private static boolean containsMirageEtl(Path pom) {
        try {
            String content = Files.readString(pom);
            // le pom racine est le seul à déclarer des modules
            return content.contains("mirage-etl") && content.contains("<modules>");
        } catch (IOException e) {
            return false;
        }
    }

    public static Path testData() {
        Path dir = repoRoot().resolve("test-data");
        // en CI, les données réelles (4 Go, non versionnées) sont absentes :
        // les tests qui en dépendent sont ignorés proprement
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(dir),
                "test-data/ absente de cet environnement — test ignoré");
        return dir;
    }

    public static Path campaign(String name) {
        Path dir = testData().resolve(name);
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(dir),
                "Campagne de test absente : " + name);
        return dir;
    }
}
