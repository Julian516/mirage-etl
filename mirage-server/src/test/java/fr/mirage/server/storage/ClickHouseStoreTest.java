package fr.mirage.server.storage;

import fr.mirage.server.config.MirageProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessResourceFailureException;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Reprise sur erreur : ClickHouse indisponible → exception de ressource
 * (reprise par la route Camel : relances puis résultat d'échec).
 */
class ClickHouseStoreTest {

    @Test
    void baseIndisponibleDonneUneErreurDeRessource(@TempDir Path tempDir) throws Exception {
        MirageProperties properties = new MirageProperties(Path.of("/tmp"), tempDir,
                new MirageProperties.Etl(true, "jdbc:clickhouse://127.0.0.1:1/default", "default", "", true, false, 300));
        ClickHouseStore store = new ClickHouseStore(properties); // l'init du schéma échoue silencieusement

        Path csv = tempDir.resolve("results.csv");
        Files.writeString(csv, "row,status\n1,found\n");

        assertThrows(DataAccessResourceFailureException.class,
                () -> store.saveCrackResults("campagne", "worker-0", csv));
    }

    @Test
    void ingestionDesactiveeNeTenteRien(@TempDir Path tempDir) {
        MirageProperties properties = new MirageProperties(Path.of("/tmp"), tempDir,
                new MirageProperties.Etl(false, "jdbc:clickhouse://127.0.0.1:1/default", "default", "", true, false, 300));
        ClickHouseStore store = new ClickHouseStore(properties);
        assertThrows(IllegalStateException.class, store::probe,
                "la sonde d'un stockage désactivé refuse de s'exécuter");
    }
}
