package fr.mirage.desktop;

import fr.mirage.desktop.api.ApiClient;
import fr.mirage.desktop.ssh.ConnectionSettings;
import fr.mirage.desktop.ssh.SshTunnelService;
import fr.mirage.desktop.ui.ConsolePanel;
import fr.mirage.desktop.ui.MainFrame;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.util.function.Consumer;

/**
 * Point d'entrée de MIRAGE Desktop.
 *
 * <p>Application Swing autonome (esthétique logicielle des années 2000 :
 * menus traditionnels, arborescence, tableaux, onglets, console
 * d'exécution). Elle ouvre automatiquement le tunnel SSH vers le master du
 * cluster au démarrage (configuration {@code ~/.mirage/desktop.properties}).
 *
 * <p>Usage : {@code java -jar mirage-desktop.jar}
 */
public final class MirageDesktopApp {

    private MirageDesktopApp() {
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception e) {
            System.err.println("Look & Feel indisponible : " + e.getMessage());
        }

        ConnectionSettings settings = ConnectionSettings.load();
        ApiClient api = new ApiClient(settings.backendUrl());

        // la console existe avant la fenêtre pour recueillir les journaux du tunnel
        ConsolePanel console = new ConsolePanel();
        Consumer<String> tunnelLog = console::log;
        SshTunnelService tunnel = new SshTunnelService(settings, tunnelLog);

        MainFrame frame = new MainFrame(api, tunnel, console, settings);
        SwingUtilities.invokeLater(() -> {
            frame.setVisible(true);
            console.log("MIRAGE Desktop démarré — backend : " + settings.backendUrl());
            console.log("Configuration : " + ConnectionSettings.CONFIG_FILE);
        });
    }
}
