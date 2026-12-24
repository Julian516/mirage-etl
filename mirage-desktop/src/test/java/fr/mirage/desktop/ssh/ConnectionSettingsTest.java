package fr.mirage.desktop.ssh;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectionSettingsTest {

    @Test
    void valeursParDefaut() {
        ConnectionSettings settings = ConnectionSettings.defaults();
        assertEquals("http://localhost:8085", settings.backendUrl());
        assertFalse(settings.tunnelEnabled());
        assertEquals(22, settings.sshPort());
        assertEquals(8085, settings.localPort());
        assertEquals(8085, settings.remotePort());
    }

    @Test
    void persistanceEtRelecture(@TempDir Path tempDir) throws Exception {
        // on contourne le fichier de configuration global en testant le format directement
        Path config = tempDir.resolve("desktop.properties");
        ConnectionSettings settings = new ConnectionSettings(
                "http://localhost:9999", true, "master.mirage.local", 2222,
                "julian", "C:\\Users\\julian\\.ssh\\id_ed25519", 18085, "localhost", 8085,
                13000, 3000, "slurm", "/srv/cluster/mirage/scripts", "/srv/cluster/mirage/bin",
                "compute", "/srv/cluster/results/campaigns-audit");

        Properties properties = new Properties();
        properties.setProperty("backendUrl", settings.backendUrl());
        properties.setProperty("tunnelEnabled", String.valueOf(settings.tunnelEnabled()));
        properties.setProperty("sshHost", settings.sshHost());
        properties.setProperty("sshPort", String.valueOf(settings.sshPort()));
        properties.setProperty("sshUser", settings.sshUser());
        properties.setProperty("sshKeyFile", settings.sshKeyFile());
        properties.setProperty("localPort", String.valueOf(settings.localPort()));
        properties.setProperty("remoteHost", settings.remoteHost());
        properties.setProperty("remotePort", String.valueOf(settings.remotePort()));
        properties.setProperty("grafanaLocalPort", String.valueOf(settings.grafanaLocalPort()));
        properties.setProperty("grafanaRemotePort", String.valueOf(settings.grafanaRemotePort()));
        properties.setProperty("orchestrationMode", settings.orchestrationMode());
        properties.setProperty("orchestrationScriptsDir", settings.orchestrationScriptsDir());
        properties.setProperty("orchestrationBinDir", settings.orchestrationBinDir());
        properties.setProperty("orchestrationPartition", settings.orchestrationPartition());
        properties.setProperty("orchestrationCampaignsRoot", settings.orchestrationCampaignsRoot());
        try (var out = Files.newOutputStream(config)) {
            properties.store(out, "test");
        }

        Properties loaded = new Properties();
        try (var in = Files.newInputStream(config)) {
            loaded.load(in);
        }
        assertEquals("http://localhost:9999", loaded.getProperty("backendUrl"));
        assertEquals("true", loaded.getProperty("tunnelEnabled"));
        assertEquals("master.mirage.local", loaded.getProperty("sshHost"));
        assertEquals("2222", loaded.getProperty("sshPort"));
        assertEquals("C:\\Users\\julian\\.ssh\\id_ed25519", loaded.getProperty("sshKeyFile"));
        assertEquals("13000", loaded.getProperty("grafanaLocalPort"));
        assertEquals("slurm", loaded.getProperty("orchestrationMode"));
        assertEquals("/srv/cluster/results/campaigns-audit", loaded.getProperty("orchestrationCampaignsRoot"));
    }

    @Test
    void laConfigurationParDefautEstEnConnexionDirecte() {
        ConnectionSettings defaults = ConnectionSettings.defaults();
        assertFalse(defaults.tunnelEnabled(),
                "en développement, le backend est atteint sans tunnel");
        assertEquals("http://localhost:3000", defaults.grafanaUrl());
        assertTrue(defaults.orchestrationMode().isEmpty(),
                "les réglages cluster par défaut sont vides : la configuration du backend s'applique");
        assertTrue(ConnectionSettings.CONFIG_FILE.toString().contains(".mirage"));
    }
}
