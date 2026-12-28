package fr.mirage.desktop.ui;

import com.fasterxml.jackson.databind.JsonNode;
import fr.mirage.desktop.api.ApiClient;
import fr.mirage.desktop.api.ApiException;
import fr.mirage.desktop.ssh.ConnectionSettings;
import fr.mirage.desktop.ssh.SshTunnelService;

import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.event.KeyEvent;

/**
 * Fenêtre principale de MIRAGE Desktop : menus traditionnels, arborescence à
 * gauche, onglets à droite (métadonnées, résultats, qualité, fichier,
 * console), barre d'état, console d'exécution.
 */
public class MainFrame extends JFrame {

    private final ApiClient api;
    private final SshTunnelService tunnel;
    private final ConsolePanel console;
    private final fr.mirage.desktop.ssh.ConnectionSettings settings;
    private final TreePanel treePanel = new TreePanel();
    private final MetadataPanel metadataPanel = new MetadataPanel();
    private final ResultsPanel resultsPanel = new ResultsPanel();
    private final QualityPanel qualityPanel = new QualityPanel();
    private final FilePreviewPanel filePanel = new FilePreviewPanel();
    private final AnalysesPanel analysesPanel = new AnalysesPanel();
    private final SlurmPanel slurmPanel = new SlurmPanel();
    private final OrchestrationPanel orchestrationPanel = new OrchestrationPanel();
    private final StatusBar statusBar = new StatusBar();

    private final javax.swing.JTextField campaignPathField = new javax.swing.JTextField(28);

    private String currentCampaign;
    private JTabbedPane tabs;
    private PilotageDialog pilotageDialog;

    public MainFrame(ApiClient api, SshTunnelService tunnel, ConsolePanel console,
                     fr.mirage.desktop.ssh.ConnectionSettings settings) {
        super("MIRAGE Desktop — Exploitation des campagnes du cluster HPC MIRAGE");
        this.api = api;
        this.tunnel = tunnel;
        this.console = console;
        this.settings = settings;

        api.setLogSink(console::log);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setJMenuBar(buildMenuBar());

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treePanel, tabs = buildTabs());
        split.setDividerLocation(320);
        add(buildToolbar(), BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        add(statusBar, BorderLayout.SOUTH);

        treePanel.setSelectionListener(this::previewFile);
        analysesPanel.setCompareAction(this::compareCampaigns);
        slurmPanel.setOpenFile(this::previewFile);
        slurmPanel.setRefreshAction(this::refreshSlurm);
        orchestrationPanel.setActions(new OrchestrationPanel.Actions() {
            @Override
            public void generate(OrchestrationPanel.GenerateParams params) {
                MainFrame.this.generateCampaign(params);
            }

            @Override
            public void sort(String campaignId, int threads, String timeLimit) {
                MainFrame.this.orchestrateStep(campaignId, "sort", threads, timeLimit);
            }

            @Override
            public void crack(String campaignId, String corpus, int threads, String timeLimit) {
                MainFrame.this.crackCampaign(campaignId, corpus, threads, timeLimit);
            }

            @Override
            public void report(String campaignId) {
                MainFrame.this.orchestrateStep(campaignId, "report", 0, null);
            }

            @Override
            public void clean(String campaignId) {
                MainFrame.this.cleanCampaign(campaignId);
            }
        });
        refreshOrchestrationStatus();

        setSize(1200, 780);
        setLocationRelativeTo(null);

        // tunnel SSH automatique, puis sondage de santé (le tunnel met 1-2 s
        // à s'établir : on laisse le temps avant la première vérification)
        new Thread(() -> {
            tunnel.startIfEnabled();
            onEdt(() -> statusBar.setTunnel(tunnel.statusLine()));
            try {
                Thread.sleep(4000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            checkHealth();
        }, "mirage-startup").start();
    }

    private JTabbedPane buildTabs() {
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Métadonnées", metadataPanel);
        tabs.addTab("Résultats", resultsPanel);
        tabs.addTab("Qualité", qualityPanel);
        tabs.addTab("Slurm", slurmPanel);
        tabs.addTab("Analyse", analysesPanel);
        tabs.addTab("Fichier", filePanel);
        tabs.addTab("Console", console);
        return tabs;
    }

    /** Barre d'outils classique : champ de chemin + boutons carrés. */
    private javax.swing.JToolBar buildToolbar() {
        javax.swing.JToolBar bar = new javax.swing.JToolBar();
        bar.setFloatable(false);

        bar.add(new javax.swing.JLabel(" Chemin des campagnes : "));
        campaignPathField.setToolTipText("Racine des campagnes telle que vue par le backend "
                + "(/srv/cluster/results sur le cluster, /workspace/test-data dans Docker)");
        bar.add(campaignPathField);
        javax.swing.JButton apply = new javax.swing.JButton("Appliquer");
        apply.addActionListener(e -> applyCampaignPath());
        bar.add(apply);

        bar.addSeparator();

        javax.swing.JButton select = new javax.swing.JButton("Sélectionner…");
        select.addActionListener(e -> openCampaignSelector());
        bar.add(select);
        javax.swing.JButton refresh = new javax.swing.JButton("Actualiser");
        refresh.addActionListener(e -> refreshCampaigns());
        bar.add(refresh);
        javax.swing.JButton etl = new javax.swing.JButton("Lancer l'ETL");
        etl.addActionListener(e -> runEtl());
        bar.add(etl);

        bar.addSeparator();

        javax.swing.JButton tunnel = new javax.swing.JButton("Tunnel SSH…");
        tunnel.addActionListener(e -> openConnectionDialog());
        bar.add(tunnel);

        javax.swing.JButton grafana = new javax.swing.JButton("Grafana");
        grafana.setToolTipText("Ouvre les dashboards Grafana dans le navigateur ("
                + settings.grafanaUrl() + " — tunnel SSH si activé)");
        grafana.addActionListener(e -> openGrafana());
        bar.add(grafana);

        javax.swing.JButton newCampaign = new javax.swing.JButton("Nouvelle campagne…");
        newCampaign.setToolTipText("Pilote une nouvelle campagne : génération → tri → crackage → rapport");
        newCampaign.addActionListener(e -> openPilotage());
        bar.add(newCampaign);

        return bar;
    }

    /** Ouvre la fenêtre de pilotage (création et conduite d'une campagne). */
    private void openPilotage() {
        if (pilotageDialog == null) {
            pilotageDialog = new PilotageDialog(this, orchestrationPanel);
        }
        // la fenêtre hérite de la campagne sélectionnée dans la fenêtre principale
        orchestrationPanel.setCampaign(currentCampaign);
        pilotageDialog.setVisible(true);
    }

    /** Ouvre Grafana dans le navigateur (port local du tunnel). */
    private void openGrafana() {
        try {
            java.awt.Desktop.getDesktop().browse(java.net.URI.create(settings.grafanaUrl()));
            console.log("Grafana ouvert : " + settings.grafanaUrl());
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this,
                    "Impossible d'ouvrir le navigateur sur " + settings.grafanaUrl()
                            + " : " + e.getMessage(),
                    "Grafana", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Applique le chemin des campagnes saisi à la configuration du backend. */
    private void applyCampaignPath() {
        String path = campaignPathField.getText().trim();
        runBackground("Application du chemin des campagnes", () -> {
            JsonNode config = api.setResultsRoot(path);
            String applied = config.path("resultsRoot").asText();
            console.log("Chemin des campagnes appliqué : " + applied);
            onEdt(() -> campaignPathField.setText(applied));
            refreshCampaigns();
            return "Chemin des campagnes : " + applied;
        });
    }

    private JMenuBar buildMenuBar() {
        JMenuBar bar = new JMenuBar();

        JMenu file = new JMenu("Fichier");
        JMenuItem quit = new JMenuItem("Quitter");
        quit.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q, KeyEvent.CTRL_DOWN_MASK));
        quit.addActionListener(e -> exit());
        file.add(quit);
        bar.add(file);

        JMenu campaign = new JMenu("Campagne");
        JMenuItem select = new JMenuItem("Sélectionner par Job ID…");
        select.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, KeyEvent.CTRL_DOWN_MASK));
        select.addActionListener(e -> openCampaignSelector());
        campaign.add(select);
        JMenuItem refresh = new JMenuItem("Actualiser la liste des campagnes");
        refresh.addActionListener(e -> refreshCampaigns());
        campaign.add(refresh);
        campaign.addSeparator();
        JMenuItem reload = new JMenuItem("Recharger la campagne courante");
        reload.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_R, KeyEvent.CTRL_DOWN_MASK));
        reload.addActionListener(e -> loadCampaign(currentCampaign));
        campaign.add(reload);
        campaign.addSeparator();
        JMenuItem runEtl = new JMenuItem("Lancer l'ETL complet…");
        runEtl.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_E, KeyEvent.CTRL_DOWN_MASK));
        runEtl.addActionListener(e -> runEtl());
        campaign.add(runEtl);
        campaign.addSeparator();
        JMenuItem newCampaign = new JMenuItem("Nouvelle campagne (pilotage)…");
        newCampaign.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, KeyEvent.CTRL_DOWN_MASK));
        newCampaign.addActionListener(e -> openPilotage());
        campaign.add(newCampaign);
        bar.add(campaign);

        JMenu tools = new JMenu("Outils");
        JMenuItem connection = new JMenuItem("Connexion…");
        connection.addActionListener(e -> openConnectionDialog());
        tools.add(connection);
        JMenuItem tunnelRestart = new JMenuItem("Relancer le tunnel SSH");
        tunnelRestart.addActionListener(e -> {
            tunnel.restart();
            statusBar.setTunnel(tunnel.statusLine());
        });
        tools.add(tunnelRestart);
        JMenuItem health = new JMenuItem("Vérifier la connexion au backend");
        health.addActionListener(e -> checkHealth());
        tools.add(health);
        tools.addSeparator();
        JMenuItem compare = new JMenuItem("Comparer des campagnes…");
        compare.addActionListener(e -> {
            tabs.setSelectedComponent(analysesPanel);
            refreshCampaignListForComparison();
        });
        tools.add(compare);
        bar.add(tools);

        JMenu help = new JMenu("Aide");
        JMenuItem about = new JMenuItem("À propos");
        about.addActionListener(e -> JOptionPane.showMessageDialog(this,
                "MIRAGE Desktop\n\nPoint d'entrée unique d'exploitation des campagnes\n"
                        + "expérimentales du cluster HPC MIRAGE.\n\n"
                        + "Backend : " + api.baseUrl() + "\n" + tunnel.statusLine(),
                "À propos", JOptionPane.INFORMATION_MESSAGE));
        help.add(about);
        bar.add(help);

        return bar;
    }

    // ------------------------------------------------------------ campagnes

    private void openCampaignSelector() {
        CampaignSelectorDialog dialog = new CampaignSelectorDialog(this, api, console);
        dialog.setOnSelected(this::loadCampaign);
        dialog.setVisible(true);
    }

    private void refreshCampaigns() {
        runBackground("Actualisation des campagnes", () -> {
            JsonNode discovered = api.refreshCampaigns();
            int count = discovered.size();
            console.log("Découverte : " + count + " campagne(s)");
            return "Découverte terminée : " + count + " campagne(s)";
        });
    }

    private void loadCampaign(String campaignId) {
        if (campaignId == null || campaignId.isBlank()) {
            return;
        }
        currentCampaign = campaignId;
        statusBar.setCampaign(campaignId);
        setTitle("MIRAGE Desktop — " + campaignId);
        // la fenêtre de pilotage adopte IMMÉDIATEMENT la sélection de la
        // fenêtre principale (nettoyage, tri, crackage… sans recréer)
        orchestrationPanel.setCampaign(campaignId);
        runBackground("Lecture de la campagne " + campaignId, () -> {
            JsonNode scan = api.campaign(campaignId);
            JsonNode results = api.results(campaignId);
            JsonNode quality = api.quality(campaignId);
            JsonNode tree = api.tree(campaignId);
            JsonNode statistics = api.statistics(campaignId);
            JsonNode slurm = api.slurm(campaignId);
            long totalBytes = scan.path("totalBytes").asLong(0);
            int workers = scan.path("workers").size();
            onEdt(() -> {
                metadataPanel.showCampaign(scan);
                resultsPanel.showResults(results);
                qualityPanel.showQuality(quality);
                treePanel.showTree(tree);
                analysesPanel.showStatistics(statistics);
                slurmPanel.showReport(slurm);
                orchestrationPanel.setCampaign(campaignId);
            });
            console.log("Campagne " + campaignId + " chargée : "
                    + workers + " workers, " + TreePanel.formatSize(totalBytes));
            return "Campagne " + campaignId + " chargée";
        });
    }

    private void refreshCampaignListForComparison() {
        runBackground("Liste des campagnes", () -> {
            JsonNode campaigns = api.campaigns();
            java.util.List<String> ids = new java.util.ArrayList<>();
            campaigns.forEach(node -> ids.add(node.path("campaign_id").asText()));
            javax.swing.SwingUtilities.invokeLater(() -> {
                analysesPanel.setCampaigns(ids);
                if (currentCampaign != null) {
                    for (int i = 0; i < ids.size(); i++) {
                        if (!ids.get(i).equals(currentCampaign)) {
                            analysesPanel.setLeftCampaign(currentCampaign);
                            analysesPanel.setRightCampaign(ids.get(i));
                            break;
                        }
                    }
                }
            });
            return "Liste des campagnes prête pour la comparaison";
        });
    }

    private void compareCampaigns() {
        String left = analysesPanel.leftCampaignId();
        String right = analysesPanel.rightCampaignId();
        if (left == null || right == null || left.isBlank() || right.isBlank()) {
            JOptionPane.showMessageDialog(this,
                    "Sélectionnez deux campagnes à comparer (menu Outils → Comparer des campagnes…).",
                    "Comparaison", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String leftId = left;
        String rightId = right;
        runBackground("Comparaison " + leftId + " ↔ " + rightId, () -> {
            JsonNode rows = api.compare(leftId, rightId);
            java.util.List<java.util.Map<String, Object>> table = new java.util.ArrayList<>();
            rows.forEach(row -> {
                java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
                map.put("label", row.path("label").asText());
                map.put("unit", row.path("unit").asText(""));
                map.put(leftId, numeric(row.path(leftId)));
                map.put(rightId, numeric(row.path(rightId)));
                table.add(map);
            });
            onEdt(() -> analysesPanel.showComparison(table, leftId, rightId));
            return "Comparaison " + leftId + " ↔ " + rightId + " terminée";
        });
    }

    private static Object numeric(JsonNode value) {
        if (value.isNumber()) {
            return value.asDouble();
        }
        return value.asText("—");
    }

    private static void onEdt(Runnable action) {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            javax.swing.SwingUtilities.invokeLater(action);
        }
    }

    private void previewFile(String relativePath) {
        if (currentCampaign == null || relativePath == null || relativePath.isBlank()) {
            return;
        }
        runBackground("Lecture de " + relativePath, () -> {
            try {
                JsonNode file = api.file(currentCampaign, relativePath);
                onEdt(() -> filePanel.showFile(file));
                return "Fichier " + relativePath + " affiché";
            } catch (ApiException e) {
                console.log("[ERREUR] Lecture de " + relativePath + " : " + e.getMessage());
                onEdt(() -> filePanel.showError(relativePath, e.getMessage()));
                return "Aperçu indisponible pour " + relativePath;
            }
        }, false);
    }

    private void refreshSlurm() {
        if (currentCampaign == null) {
            return;
        }
        String campaignId = currentCampaign;
        runBackground("Actualisation de l'état Slurm", () -> {
            JsonNode slurm = api.slurm(campaignId);
            onEdt(() -> slurmPanel.showReport(slurm));
            return "État Slurm actualisé : " + slurm.path("message").asText();
        }, false);
    }

    // -------------------------------------------------------------- pilotage

    /** Affiche le mode de pilotage (simulation ou slurm) dans l'onglet Pilotage. */
    private void refreshOrchestrationStatus() {
        runBackground("État du pilotage", () -> {
            JsonNode status = api.orchestrationStatus();
            String mode = status.path("mode").asText("?");
            String root = status.path("campaignsRoot").asText("?");
            onEdt(() -> orchestrationPanel.showStatus(mode, root));
            console.log("Pilotage : mode " + mode + ", campagnes sous " + root);
            return "Pilotage : mode " + mode;
        }, false);
    }

    /** Crée la campagne (génération) et la sélectionne. */
    private void generateCampaign(OrchestrationPanel.GenerateParams params) {
        runBackground("Création de la campagne (" + params.algorithm() + ")", () -> {
            var body = new com.fasterxml.jackson.databind.node.ObjectNode(
                    com.fasterxml.jackson.databind.node.JsonNodeFactory.instance);
            body.put("profile", params.profile());
            body.put("algorithm", params.algorithm());
            body.put("charset", params.charset());
            body.put("minLength", params.minLength());
            body.put("maxLength", params.maxLength());
            body.put("index", params.index());
            body.put("chainLength", params.chainLength());
            body.put("chainsPerWorker", params.chainsPerWorker());
            body.put("threads", params.threads());
            body.put("workers", params.workers());
            body.put("timeLimit", params.timeLimit());

            JsonNode result = api.orchestrationGenerate(body);
            String campaignId = result.path("campaignId").asText();
            long jobId = result.path("jobId").asLong();
            String message = result.path("message").asText();
            console.log("Génération : " + message + " — job Slurm " + jobId);
            onEdt(() -> {
                orchestrationPanel.setCampaign(campaignId);
                orchestrationPanel.showStepResult("gen", jobId, message);
            });
            refreshCampaigns();
            loadCampaign(campaignId);
            return message + " — job " + jobId;
        });
    }

    /** Soumet le tri ou le rapport d'une campagne pilotée. */
    private void orchestrateStep(String campaignId, String step, int threads, String timeLimit) {
        if (campaignId == null || campaignId.isBlank()) {
            JOptionPane.showMessageDialog(this,
                    "Aucune campagne associée à la fenêtre de pilotage.\n\n"
                            + "Sélectionnez une campagne dans la fenêtre principale\n"
                            + "(Campagne → Sélectionner par Job ID…) — elle sera adoptée\n"
                            + "automatiquement — ou créez-en une (étape 1. GÉNÉRER).",
                    "Pilotage", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String id = campaignId;
        runBackground("Soumission de l'étape " + step, () -> {
            var body = new com.fasterxml.jackson.databind.node.ObjectNode(
                    com.fasterxml.jackson.databind.node.JsonNodeFactory.instance);
            body.put("threads", threads);
            if (timeLimit != null) {
                body.put("timeLimit", timeLimit);
            }
            JsonNode result = api.orchestrationStep(id, step, body);
            Long jobId = result.path("jobId").isNull() ? null : result.path("jobId").asLong();
            String message = result.path("message").asText();
            console.log(step + " : " + message + (jobId != null ? " — job Slurm " + jobId : ""));
            onEdt(() -> orchestrationPanel.showStepResult(step, jobId, message));
            refreshSlurm();
            return step + " : " + message;
        });
    }

    /** Soumet le crackage avec le corpus saisi. */
    private void crackCampaign(String campaignId, String corpus, int threads, String timeLimit) {
        if (campaignId == null || campaignId.isBlank()) {
            JOptionPane.showMessageDialog(this,
                    "Aucune campagne associée à la fenêtre de pilotage. Sélectionnez-en une dans la fenêtre principale (elle sera adoptée automatiquement) ou créez-en une (étape 1. GÉNÉRER).",
                    "Pilotage", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String id = campaignId;
        runBackground("Soumission du crackage", () -> {
            var body = new com.fasterxml.jackson.databind.node.ObjectNode(
                    com.fasterxml.jackson.databind.node.JsonNodeFactory.instance);
            body.put("corpusPath", corpus);
            body.put("threads", threads);
            body.put("timeLimit", timeLimit);
            JsonNode result = api.orchestrationStep(id, "crack", body);
            Long jobId = result.path("jobId").isNull() ? null : result.path("jobId").asLong();
            String message = result.path("message").asText();
            console.log("crack : " + message + (jobId != null ? " — job Slurm " + jobId : ""));
            onEdt(() -> orchestrationPanel.showStepResult("crack", jobId, message));
            refreshSlurm();
            return "crack : " + message;
        });
    }

    /** Nettoie les sorties du crackage (avec confirmation). */
    private void cleanCampaign(String campaignId) {
        if (campaignId == null || campaignId.isBlank()) {
            JOptionPane.showMessageDialog(this,
                    "Aucune campagne associée à la fenêtre de pilotage. Sélectionnez-en une dans la fenêtre principale (elle sera adoptée automatiquement) ou créez-en une (étape 1. GÉNÉRER).",
                    "Pilotage", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int choice = JOptionPane.showConfirmDialog(this,
                "Supprimer toutes les sorties du crackage de " + campaignId + " ?\n\n"
                        + "results.csv, checkpoint (results.csv.state), rcrack.log et metrics.json\n"
                        + "des workers seront supprimés pour resoumettre proprement.\n"
                        + "Les tables, métadonnées et autres données sont conservées.",
                "Nettoyer le crackage", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) {
            return;
        }
        String id = campaignId;
        runBackground("Nettoyage du crackage", () -> {
            var body = new com.fasterxml.jackson.databind.node.ObjectNode(
                    com.fasterxml.jackson.databind.node.JsonNodeFactory.instance);
            JsonNode result = api.orchestrationStep(id, "clean", body);
            int deleted = result.path("deleted").size();
            String message = result.path("message").asText();
            console.log("clean : " + message);
            return "clean : " + deleted + " fichier(s) supprimé(s)";
        });
    }

    private void runEtl() {
        if (currentCampaign == null) {
            JOptionPane.showMessageDialog(this, "Sélectionnez d'abord une campagne (menu Campagne).",
                    "ETL", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int choice = JOptionPane.showConfirmDialog(this,
                "Lancer l'ETL complet de la campagne " + currentCampaign + " ?\n\n"
                        + "Extraction → validation → consolidation → ingestion ClickHouse → historisation PostgreSQL.\n"
                        + "Les fichiers d'origine ne sont pas modifiés.",
                "Lancer l'ETL", JOptionPane.OK_CANCEL_OPTION);
        if (choice != JOptionPane.OK_OPTION) {
            return;
        }
        String campaignId = currentCampaign;
        runBackground("ETL " + campaignId, () -> {
            long start = System.currentTimeMillis();
            JsonNode result = api.runEtl(campaignId);
            long seconds = (System.currentTimeMillis() - start) / 1000;
            boolean success = result.path("success").asBoolean(false);
            String message = result.path("message").asText("?");
            console.log("ETL " + campaignId + " : " + (success ? "SUCCÈS" : "ÉCHEC")
                    + " (" + seconds + " s) — " + message);
            loadCampaign(campaignId);
            return "ETL " + campaignId + " : " + (success ? "succès" : "échec") + " en " + seconds + " s";
        });
    }

    // ------------------------------------------------------------- connexion

    private void openConnectionDialog() {
        ConnectionSettings settings = ConnectionSettings.load();
        ConnectionDialog dialog = new ConnectionDialog(this, settings);
        dialog.setVisible(true);
        if (!dialog.isConfirmed()) {
            return;
        }
        ConnectionSettings updated = dialog.toSettings();
        updated.save();
        console.log("Configuration de connexion mise à jour : " + updated.backendUrl()
                + (updated.tunnelEnabled() ? " (tunnel SSH activé)" : " (connexion directe)"));
        pushOrchestrationSettings();
        JOptionPane.showMessageDialog(this,
                "La configuration prendra effet au prochain démarrage.\n"
                        + "(Pour l'appliquer immédiatement, relancez le tunnel via le menu Outils.)",
                "Connexion", JOptionPane.INFORMATION_MESSAGE);
    }

    private void checkHealth() {
        runBackground("Vérification du backend", () -> {
            JsonNode health = null;
            String lastError = "";
            for (int attempt = 1; attempt <= 3 && health == null; attempt++) {
                try {
                    health = api.health();
                } catch (ApiException e) {
                    lastError = e.getMessage();
                    console.log("Backend pas encore joignable (essai " + attempt + "/3)…");
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            if (health == null) {
                throw new ApiException(lastError);
            }
            String postgres = health.path("postgres").asText("?");
            String clickhouse = health.path("clickhouse").asText("?");
            String root = health.path("resultsRoot").asText("");
            console.log("Backend joignable : PostgreSQL=" + postgres + ", ClickHouse=" + clickhouse);
            onEdt(() -> {
                statusBar.setTunnel(tunnel.statusLine());
                if (!root.isBlank() && campaignPathField.getText().isBlank()) {
                    campaignPathField.setText(root);
                }
            });
            pushOrchestrationSettings();
            return "Backend joignable (PostgreSQL=" + postgres + ", ClickHouse=" + clickhouse + ")";
        });
    }

    /** Applique au backend les réglages du cluster (scripts, partition, mode…). */
    private void pushOrchestrationSettings() {
        var body = new com.fasterxml.jackson.databind.node.ObjectNode(
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance);
        body.put("mode", settings.orchestrationMode() == null ? "" : settings.orchestrationMode());
        body.put("scriptsDir", settings.orchestrationScriptsDir() == null ? "" : settings.orchestrationScriptsDir());
        body.put("binDir", settings.orchestrationBinDir() == null ? "" : settings.orchestrationBinDir());
        body.put("partition", settings.orchestrationPartition() == null ? "" : settings.orchestrationPartition());
        body.put("campaignsRoot", settings.orchestrationCampaignsRoot() == null ? "" : settings.orchestrationCampaignsRoot());
        runBackground("Application des réglages du cluster", () -> {
            api.setOrchestration(body);
            JsonNode status = api.orchestrationStatus();
            String mode = status.path("mode").asText("?");
            String root = status.path("campaignsRoot").asText("?");
            onEdt(() -> orchestrationPanel.showStatus(mode, root));
            console.log("Réglages cluster appliqués : mode " + mode + ", campagnes " + root);
            return "Réglages cluster : mode " + mode;
        }, false);
    }

    // ---------------------------------------------------------- exécutions

    /** Exécute une tâche en arrière-plan, avec état et journal console. */
    private void runBackground(String label, BackgroundTask task) {
        runBackground(label, task, true);
    }

    private void runBackground(String label, BackgroundTask task, boolean reportSuccess) {
        statusBar.setState(label + "…");
        console.log(label + "…");
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return task.run();
            }

            @Override
            protected void done() {
                try {
                    String result = get();
                    if (reportSuccess) {
                        statusBar.setState(result);
                        console.log(result);
                    }
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    String message = cause instanceof ApiException
                            ? cause.getMessage()
                            : label + " : " + cause.getMessage();
                    statusBar.setState("Erreur");
                    console.log("[ERREUR] " + message);
                    if (reportSuccess) {
                        JOptionPane.showMessageDialog(MainFrame.this, message, label,
                                JOptionPane.ERROR_MESSAGE);
                    }
                }
            }
        }.execute();
    }

    private void exit() {
        tunnel.shutdown();
        console.log("Application fermée.");
        dispose();
        System.exit(0);
    }

    @FunctionalInterface
    private interface BackgroundTask {
        String run() throws Exception;
    }
}
