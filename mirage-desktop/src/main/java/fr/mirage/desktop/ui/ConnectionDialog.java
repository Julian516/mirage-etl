package fr.mirage.desktop.ui;

import fr.mirage.desktop.ssh.ConnectionSettings;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.border.TitledBorder;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/**
 * Fenêtre « Connexion » : backend (API), tunnel SSH, Grafana et réglages
 * du cluster, expliqués section par section, avec l'aperçu en direct de la
 * commande SSH qui sera exécutée.
 *
 * <p>À retenir : le desktop ne lit aucun fichier. Il interroge le backend
 * (API) qui lit {@code /srv/cluster/results} sur le master. Le tunnel SSH
 * rend les ports du master accessibles en {@code localhost} sur le poste :
 * {@code 8085} pour l'API, {@code 3000} pour Grafana.
 */
public class ConnectionDialog extends JDialog {

    private final JTextField backendUrl = new JTextField(24);
    private final JCheckBox tunnelEnabled = new JCheckBox("Activer le tunnel SSH au démarrage");
    private final JTextField sshHost = new JTextField(18);
    private final JTextField sshPort = new JTextField(6);
    private final JTextField sshUser = new JTextField(12);
    private final JTextField sshKeyFile = new JTextField(18);
    private final JTextField localPort = new JTextField(6);
    private final JTextField remoteHost = new JTextField(12);
    private final JTextField remotePort = new JTextField(6);
    private final JTextField grafanaLocalPort = new JTextField(6);
    private final JTextField grafanaRemotePort = new JTextField(6);
    private final JComboBox<String> orchestrationMode = new JComboBox<>(new String[]{"", "slurm", "simulation"});
    private final JTextField orchestrationScriptsDir = new JTextField(22);
    private final JTextField orchestrationBinDir = new JTextField(22);
    private final JTextField orchestrationPartition = new JTextField(14);
    private final JTextField orchestrationCampaignsRoot = new JTextField(22);
    private final JLabel sshCommandPreview = new JLabel(" ");

    private boolean confirmed = false;

    public ConnectionDialog(JFrame owner, ConnectionSettings settings) {
        super(owner, "Connexion : backend, tunnel SSH, Grafana et cluster", true);
        setLayout(new BorderLayout(8, 8));

        backendUrl.setText(settings.backendUrl());
        tunnelEnabled.setSelected(settings.tunnelEnabled());
        sshHost.setText(settings.sshHost());
        sshPort.setText(String.valueOf(settings.sshPort()));
        sshUser.setText(settings.sshUser());
        sshKeyFile.setText(settings.sshKeyFile());
        localPort.setText(String.valueOf(settings.localPort()));
        remoteHost.setText(settings.remoteHost());
        remotePort.setText(String.valueOf(settings.remotePort()));
        grafanaLocalPort.setText(String.valueOf(settings.grafanaLocalPort()));
        grafanaRemotePort.setText(String.valueOf(settings.grafanaRemotePort()));
        orchestrationMode.setSelectedItem(settings.orchestrationMode() == null ? "" : settings.orchestrationMode());
        orchestrationScriptsDir.setText(settings.orchestrationScriptsDir());
        orchestrationBinDir.setText(settings.orchestrationBinDir());
        orchestrationPartition.setText(settings.orchestrationPartition());
        orchestrationCampaignsRoot.setText(settings.orchestrationCampaignsRoot());

        JPanel content = new JPanel(new GridBagLayout());
        GridBagConstraints outer = new GridBagConstraints();
        outer.insets = new Insets(4, 8, 4, 8);
        outer.fill = GridBagConstraints.HORIZONTAL;
        outer.weightx = 1;
        outer.gridx = 0;

        outer.gridy = 0;
        content.add(buildBackendSection(), outer);

        outer.gridy = 1;
        content.add(buildTunnelSection(), outer);

        outer.gridy = 2;
        content.add(buildGrafanaSection(), outer);

        outer.gridy = 3;
        content.add(buildClusterSection(), outer);

        outer.gridy = 4;
        content.add(buildSshPreview(), outer);

        outer.gridy = 5;
        JTextArea explanation = new JTextArea(
                "Comment ça marche : le desktop ne lit aucun fichier. Il interroge le backend (API), "
                        + "qui lit /srv/cluster/results sur le master. Le tunnel SSH rend le port 8085 (API) "
                        + "et le port 3000 (Grafana) du master accessibles en localhost sur votre PC. "
                        + "Les réglages du cluster (scripts, binaires, partition) sont appliqués au backend "
                        + "et priment sur sa configuration. En développement (tout sur votre PC via Docker), "
                        + "laissez le tunnel décoché et les champs cluster vides.");
        explanation.setEditable(false);
        explanation.setLineWrap(true);
        explanation.setWrapStyleWord(true);
        explanation.setOpaque(false);
        explanation.setBorder(BorderFactory.createTitledBorder("Résumé"));
        content.add(explanation, outer);

        add(content, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton ok = new JButton("Enregistrer");
        ok.addActionListener(e -> {
            confirmed = true;
            dispose();
        });
        JButton cancel = new JButton("Annuler");
        cancel.addActionListener(e -> dispose());
        buttons.add(ok);
        buttons.add(cancel);
        add(buttons, BorderLayout.SOUTH);

        // quand le tunnel est activé, l'API devient le port local du tunnel
        tunnelEnabled.addActionListener(e -> {
            syncBackendUrl();
            refreshSshPreview();
        });
        localPort.addActionListener(e -> {
            if (tunnelEnabled.isSelected()) {
                syncBackendUrl();
            }
        });

        pack();
        setSize(680, Math.max(getHeight(), 860));
        setLocationRelativeTo(owner);
    }

    private JPanel buildBackendSection() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(titled("1. Backend — l'API REST qui lit les campagnes"));
        GridBagConstraints c = grid();
        addRow(panel, c, 0, "URL de l'API :", backendUrl,
                "Adresse du backend. En dev : http://localhost:8085. "
                        + "Avec tunnel : http://localhost:<port local> (le bout du tunnel sur votre PC).");
        return panel;
    }

    private JPanel buildTunnelSection() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(titled("2. Tunnel SSH vers le master du cluster (décoché en dev)"));
        GridBagConstraints c = grid();

        c.gridy = 0;
        c.gridwidth = 2;
        panel.add(tunnelEnabled, c);

        addRow(panel, c, 1, "Hôte SSH :", sshHost,
                "Le master du cluster (ex. master.mirage.local).");
        addRow(panel, c, 2, "Port SSH :", sshPort, "Port SSH du master (22 par défaut).");
        addRow(panel, c, 3, "Utilisateur :", sshUser, "Votre compte sur le master.");
        addRow(panel, c, 4, "Clé privée :", sshKeyFile,
                "Chemin de votre clé SSH (laisser vide pour utiliser l'agent ssh).");
        addRow(panel, c, 5, "Port local API :", localPort,
                "Port sur VOTRE PC où l'API du master sera accessible (8085).");
        addRow(panel, c, 6, "Hôte distant :", remoteHost,
                "Où tourne le backend, vu depuis le master (localhost s'il y tourne).");
        addRow(panel, c, 7, "Port distant API :", remotePort,
                "Port du backend sur le master (8085).");
        return panel;
    }

    private JPanel buildGrafanaSection() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(titled("3. Grafana — dashboards, transportés par le même tunnel"));
        GridBagConstraints c = grid();
        addRow(panel, c, 0, "Port local Grafana :", grafanaLocalPort,
                "Port sur VOTRE PC où Grafana sera accessible (3000). Le bouton « Grafana » "
                        + "du desktop ouvre http://localhost:<ce port> dans votre navigateur.");
        addRow(panel, c, 1, "Port distant Grafana :", grafanaRemotePort,
                "Port de Grafana sur le master (3000).");
        return panel;
    }

    private JPanel buildClusterSection() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(titled("4. Cluster — pilotage (scripts et Slurm, appliqués au backend)"));
        GridBagConstraints c = grid();

        c.gridy = 0;
        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 0;
        panel.add(new JLabel("Mode de pilotage :"), c);
        c.gridx = 1;
        c.gridwidth = 1;
        c.weightx = 1;
        orchestrationMode.setToolTipText(
                "Vide = configuration du backend (.env). slurm = exécute les scripts du cluster. "
                        + "simulation = soumissions factices (développement).");
        panel.add(orchestrationMode, c);
        c.gridx = 0;
        c.weightx = 0;

        addRow(panel, c, 1, "Scripts (répertoire) :", orchestrationScriptsDir,
                "Où vivent submit-rainbow.sh / rsort / rcrack / report sur le master "
                        + "(ex. /srv/cluster/mirage/scripts). Vide = configuration du backend.");
        addRow(panel, c, 2, "Binaires (répertoire) :", orchestrationBinDir,
                "Où sont rtgen/rtsort/rcrack/rtdump (ex. /srv/cluster/mirage/bin).");
        addRow(panel, c, 3, "Partition Slurm :", orchestrationPartition,
                "Nom de la partition (à vérifier avec sinfo). Vide = configuration du backend.");
        addRow(panel, c, 4, "Campagnes (création) :", orchestrationCampaignsRoot,
                "Où le pilotage crée les nouvelles campagnes (ex. /srv/cluster/results/campaigns-audit).");
        return panel;
    }

    /** Aperçu en direct de la commande SSH exacte qui sera exécutée. */
    private JPanel buildSshPreview() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(titled("Commande SSH qui sera lancée"));
        sshCommandPreview.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        // mise à jour à chaque modification des champs du tunnel
        java.awt.event.KeyAdapter listener = new java.awt.event.KeyAdapter() {
            @Override
            public void keyReleased(java.awt.event.KeyEvent e) {
                refreshSshPreview();
            }
        };
        for (JTextField field : new JTextField[]{sshHost, sshPort, sshUser, sshKeyFile,
                localPort, remoteHost, remotePort, grafanaLocalPort, grafanaRemotePort}) {
            field.addKeyListener(listener);
        }
        refreshSshPreview();
        panel.add(sshCommandPreview, BorderLayout.CENTER);
        return panel;
    }

    private void refreshSshPreview() {
        StringBuilder command = new StringBuilder("<html><code>ssh -N");
        command.append("<br>&nbsp;&nbsp;-L ").append(localPort.getText().trim()).append(":")
                .append(remoteHost.getText().trim()).append(":").append(remotePort.getText().trim());
        command.append("<br>&nbsp;&nbsp;-L ").append(grafanaLocalPort.getText().trim()).append(":")
                .append(remoteHost.getText().trim()).append(":").append(grafanaRemotePort.getText().trim());
        command.append("<br>&nbsp;&nbsp;-p ").append(sshPort.getText().trim());
        command.append("<br>&nbsp;&nbsp;-o ExitOnForwardFailure=yes");
        command.append("<br>&nbsp;&nbsp;-o ServerAliveInterval=30");
        command.append("<br>&nbsp;&nbsp;-o StrictHostKeyChecking=accept-new");
        if (!sshKeyFile.getText().isBlank()) {
            command.append("<br>&nbsp;&nbsp;-i ").append(sshKeyFile.getText().trim());
        }
        command.append("<br>&nbsp;&nbsp;").append(sshUser.getText().trim())
                .append("@").append(sshHost.getText().trim());
        command.append("</code></html>");
        sshCommandPreview.setText(command.toString());
    }

    /** Quand le tunnel est activé, l'URL de l'API suit le port local. */
    private void syncBackendUrl() {
        if (tunnelEnabled.isSelected()) {
            String current = backendUrl.getText().trim();
            if (current.isEmpty() || current.startsWith("http://localhost")) {
                backendUrl.setText("http://localhost:" + integer(localPort, 8085));
            }
        }
    }

    private static void addRow(JPanel panel, GridBagConstraints c, int y, String label,
                               JTextField field, String tooltip) {
        c.gridy = y;
        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 0;
        panel.add(new JLabel(label), c);
        c.gridx = 1;
        c.weightx = 1;
        field.setToolTipText(tooltip);
        panel.add(field, c);
        c.gridx = 0;
        c.weightx = 0;
    }

    private static GridBagConstraints grid() {
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        return c;
    }

    private static TitledBorder titled(String title) {
        return BorderFactory.createTitledBorder(title);
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public ConnectionSettings toSettings() {
        return new ConnectionSettings(
                text(backendUrl), tunnelEnabled.isSelected(), text(sshHost),
                integer(sshPort, 22), text(sshUser), text(sshKeyFile),
                integer(localPort, 8085), text(remoteHost), integer(remotePort, 8085),
                integer(grafanaLocalPort, 3000), integer(grafanaRemotePort, 3000),
                text(orchestrationMode), text(orchestrationScriptsDir), text(orchestrationBinDir),
                text(orchestrationPartition), text(orchestrationCampaignsRoot));
    }

    private static String text(JTextField field) {
        return field.getText().trim();
    }

    private static String text(JComboBox<String> combo) {
        Object selected = combo.getSelectedItem();
        return selected == null ? "" : selected.toString().trim();
    }

    private static int integer(JTextField field, int fallback) {
        try {
            return Integer.parseInt(field.getText().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
