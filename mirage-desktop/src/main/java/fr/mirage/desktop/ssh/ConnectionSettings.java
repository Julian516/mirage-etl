package fr.mirage.desktop.ssh;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Paramètres de connexion de l'application desktop : backend HTTP (port
 * local du tunnel), tunnel SSH vers le master, port Grafana (transporté
 * par le même tunnel) et réglages du cluster pour le pilotage (mode,
 * scripts, binaires, partition, racine des campagnes) — ces derniers sont
 * appliqués au backend à chaud et prennent le pas sur sa configuration.
 *
 * <p>Persistés dans {@code ~/.mirage/desktop.properties} (créés au premier
 * lancement avec des valeurs par défaut, modifiables via
 * Outils → Connexion… ou le bouton « Tunnel SSH… »).
 */
public record ConnectionSettings(
        String backendUrl,
        boolean tunnelEnabled,
        String sshHost,
        int sshPort,
        String sshUser,
        String sshKeyFile,
        int localPort,
        String remoteHost,
        int remotePort,
        int grafanaLocalPort,
        int grafanaRemotePort,
        String orchestrationMode,
        String orchestrationScriptsDir,
        String orchestrationBinDir,
        String orchestrationPartition,
        String orchestrationCampaignsRoot) {

    public static final Path CONFIG_FILE = Path.of(System.getProperty("user.home"), ".mirage", "desktop.properties");

    public static ConnectionSettings defaults() {
        return new ConnectionSettings("http://localhost:8085", false,
                "master.mirage.local", 22, System.getProperty("user.name"), "", 8085, "localhost", 8085,
                3000, 3000, "", "", "", "", "");
    }

    /** URL locale de Grafana (port local du tunnel, ou port publié en dev). */
    public String grafanaUrl() {
        return "http://localhost:" + grafanaLocalPort;
    }

    public static ConnectionSettings load() {
        Properties properties = new Properties();
        if (Files.isRegularFile(CONFIG_FILE)) {
            try (InputStream in = Files.newInputStream(CONFIG_FILE)) {
                properties.load(in);
            } catch (IOException e) {
                System.err.println("Configuration illisible (" + CONFIG_FILE + "), valeurs par défaut : " + e.getMessage());
            }
        }
        ConnectionSettings defaults = defaults();
        return new ConnectionSettings(
                properties.getProperty("backendUrl", defaults.backendUrl()),
                Boolean.parseBoolean(properties.getProperty("tunnelEnabled", String.valueOf(defaults.tunnelEnabled()))),
                properties.getProperty("sshHost", defaults.sshHost()),
                Integer.parseInt(properties.getProperty("sshPort", String.valueOf(defaults.sshPort()))),
                properties.getProperty("sshUser", defaults.sshUser()),
                properties.getProperty("sshKeyFile", defaults.sshKeyFile()),
                Integer.parseInt(properties.getProperty("localPort", String.valueOf(defaults.localPort()))),
                properties.getProperty("remoteHost", defaults.remoteHost()),
                Integer.parseInt(properties.getProperty("remotePort", String.valueOf(defaults.remotePort()))),
                Integer.parseInt(properties.getProperty("grafanaLocalPort", String.valueOf(defaults.grafanaLocalPort()))),
                Integer.parseInt(properties.getProperty("grafanaRemotePort", String.valueOf(defaults.grafanaRemotePort()))),
                properties.getProperty("orchestrationMode", defaults.orchestrationMode()),
                properties.getProperty("orchestrationScriptsDir", defaults.orchestrationScriptsDir()),
                properties.getProperty("orchestrationBinDir", defaults.orchestrationBinDir()),
                properties.getProperty("orchestrationPartition", defaults.orchestrationPartition()),
                properties.getProperty("orchestrationCampaignsRoot", defaults.orchestrationCampaignsRoot()));
    }

    public void save() {
        Properties properties = new Properties();
        properties.setProperty("backendUrl", backendUrl);
        properties.setProperty("tunnelEnabled", String.valueOf(tunnelEnabled));
        properties.setProperty("sshHost", sshHost);
        properties.setProperty("sshPort", String.valueOf(sshPort));
        properties.setProperty("sshUser", sshUser);
        properties.setProperty("sshKeyFile", sshKeyFile);
        properties.setProperty("localPort", String.valueOf(localPort));
        properties.setProperty("remoteHost", remoteHost);
        properties.setProperty("remotePort", String.valueOf(remotePort));
        properties.setProperty("grafanaLocalPort", String.valueOf(grafanaLocalPort));
        properties.setProperty("grafanaRemotePort", String.valueOf(grafanaRemotePort));
        properties.setProperty("orchestrationMode", orchestrationMode);
        properties.setProperty("orchestrationScriptsDir", orchestrationScriptsDir);
        properties.setProperty("orchestrationBinDir", orchestrationBinDir);
        properties.setProperty("orchestrationPartition", orchestrationPartition);
        properties.setProperty("orchestrationCampaignsRoot", orchestrationCampaignsRoot);
        try {
            Files.createDirectories(CONFIG_FILE.getParent());
            try (OutputStream out = Files.newOutputStream(CONFIG_FILE)) {
                properties.store(out, "Configuration MIRAGE Desktop");
            }
        } catch (IOException e) {
            System.err.println("Configuration non sauvegardée : " + e.getMessage());
        }
    }
}
