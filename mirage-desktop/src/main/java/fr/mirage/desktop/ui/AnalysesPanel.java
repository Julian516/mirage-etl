package fr.mirage.desktop.ui;

import com.fasterxml.jackson.databind.JsonNode;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Analyses scientifiques : statistiques de la campagne courante et
 * comparaison intercampagnes (moteur Hipparchus côté serveur).
 */
public class AnalysesPanel extends JPanel {

    private final DefaultTableModel statsModel = new DefaultTableModel(new Object[]{"Statistique", "Valeur"}, 0);
    private final DefaultTableModel crackModel = new DefaultTableModel(
            new Object[]{"Worker", "Cryptanalyse (s)", "Marches", "Fausses alarmes", "Trouvés"}, 0);

    private final JComboBox<String> leftCampaign = new JComboBox<>();
    private final JComboBox<String> rightCampaign = new JComboBox<>();
    private final DefaultTableModel comparisonModel = new DefaultTableModel();
    private final JLabel comparisonLabel = new JLabel("Sélectionnez deux campagnes puis Comparez.");

    public AnalysesPanel() {
        super(new BorderLayout());
        JTabbedPane tabs = new JTabbedPane();

        JPanel statsTab = new JPanel(new BorderLayout());
        JTabbedPane statsTabs = new JTabbedPane();
        statsTabs.addTab("Synthèse", new JScrollPane(new JTable(statsModel)));
        statsTabs.addTab("Crackage par worker", new JScrollPane(new JTable(crackModel)));
        statsTab.add(statsTabs, BorderLayout.CENTER);
        tabs.addTab("Campagne", statsTab);

        JPanel comparisonTab = new JPanel(new BorderLayout(8, 8));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT));
        controls.add(new JLabel("Campagne 1 :"));
        controls.add(leftCampaign);
        controls.add(new JLabel("Campagne 2 :"));
        controls.add(rightCampaign);
        JButton compare = new JButton("Comparer");
        controls.add(compare);
        controls.add(comparisonLabel);
        comparisonTab.add(controls, BorderLayout.NORTH);
        comparisonTab.add(new JScrollPane(new JTable(comparisonModel)), BorderLayout.CENTER);
        tabs.addTab("Comparaison", comparisonTab);

        add(tabs, BorderLayout.CENTER);
        compare.addActionListener(e -> onCompare());
    }

    /** Remplit la liste des campagnes proposées à la comparaison. */
    public void setCampaigns(List<String> campaignIds) {
        leftCampaign.removeAllItems();
        rightCampaign.removeAllItems();
        campaignIds.forEach(leftCampaign::addItem);
        campaignIds.forEach(rightCampaign::addItem);
    }

    /** Présélectionne la campagne de gauche de la comparaison. */
    public void setLeftCampaign(String campaignId) {
        leftCampaign.setSelectedItem(campaignId);
    }

    /** Présélectionne la campagne de droite de la comparaison. */
    public void setRightCampaign(String campaignId) {
        rightCampaign.setSelectedItem(campaignId);
    }

    /** Remplit l'onglet « Campagne » depuis {@code /statistics}. */
    public void showStatistics(JsonNode stats) {
        statsModel.setRowCount(0);
        addStat("Temps de génération (moyenne workers)", seconds(stats, "rtgen", "wallSeconds"));
        addStat("Temps de génération (écart-type)", seconds(stats, "rtgen", "wallSeconds", "std"));
        addStat("Débit de génération (moyenne)", perSecond(stats, "rtgen", "throughputPerSecond"));
        addStat("Mémoire de génération (moyenne)", bytes(stats, "rtgen", "peakRssBytes"));

        JsonNode efficiency = stats.path("efficiency");
        addStat("Cibles retrouvées", String.format(Locale.ROOT, "%.3f %%", efficiency.path("foundPct").asDouble()));
        addStat("Temps de cryptanalyse par ligne",
                Units.humanDuration(efficiency.path("secondsPerRow").asDouble()) + "/ligne");
        addStat("Fausses alarmes par ligne", String.format(Locale.ROOT, "%.4f",
                efficiency.path("falseAlarmsPerRow").asDouble()));
        addStat("Durée totale du crackage", Units.humanDuration(efficiency.path("wallSeconds").asDouble()));
        addStat("Mémoire vive maximale (crackage)", bytesNode(efficiency.path("peakRssBytes")));
        double memoryTimeProduct = efficiency.path("memoryTimeProductPerRow").asDouble();
        addStat("Produit temps × mémoire par ligne",
                Double.isNaN(memoryTimeProduct) ? "—" : Units.humanBytes(memoryTimeProduct) + "·s/ligne");

        JsonNode space = stats.path("effectiveSpace").path("summary");
        if (space.path("n").asInt() > 0) {
            addStat("Espace effectif estimé (moyenne workers)",
                    Units.grouped(space.path("mean").asDouble()));
            addStat("Espace effectif (écart-type)",
                    Units.grouped(space.path("std").asDouble()));
        }
        addStat("Coût moyen d'un pas de marche",
                Units.humanDuration(stats.path("cryptanalysisCost").path("meanStepCostSeconds").asDouble()) + "/pas");

        crackModel.setRowCount(0);
        for (JsonNode worker : stats.path("crackLog")) {
            crackModel.addRow(new Object[]{
                    worker.path("worker").asText(),
                    String.format(Locale.ROOT, "%.2f", worker.path("cryptanalysisSeconds").asDouble()),
                    worker.path("chainWalkSteps").asLong(),
                    worker.path("falseAlarms").asLong(),
                    worker.path("found").asLong() + "/" + worker.path("total").asLong()});
        }
    }

    private void addStat(String label, String value) {
        if (value != null && !value.isBlank()) {
            statsModel.addRow(new Object[]{label, value});
        }
    }

    private static String seconds(JsonNode stats, String tool, String field) {
        JsonNode node = stats.path("byTool").path(tool).path(field);
        return node.isMissingNode() || node.path("mean").isMissingNode()
                ? null : String.format(Locale.ROOT, "%.3f s", node.path("mean").asDouble());
    }

    private static String seconds(JsonNode stats, String tool, String field, String stat) {
        JsonNode node = stats.path("byTool").path(tool).path(field);
        return node.isMissingNode() || node.path(stat).isMissingNode()
                ? null : String.format(Locale.ROOT, "%.3f s", node.path(stat).asDouble());
    }

    private static String perSecond(JsonNode stats, String tool, String field) {
        JsonNode node = stats.path("byTool").path(tool).path(field);
        return node.isMissingNode() || node.path("mean").isMissingNode()
                ? null : String.format(Locale.ROOT, "%.0f /s", node.path("mean").asDouble());
    }

    private static String bytes(JsonNode stats, String tool, String field) {
        JsonNode node = stats.path("byTool").path(tool).path(field);
        if (node.isMissingNode() || node.path("mean").isMissingNode()) {
            return null;
        }
        return bytesNode(node.path("mean"));
    }

    private static String bytesNode(JsonNode value) {
        if (value.isMissingNode()) {
            return null;
        }
        long bytes = value.asLong();
        if (bytes >= 1024L * 1024 * 1024) {
            return String.format(Locale.ROOT, "%.2f Gio", bytes / (1024.0 * 1024 * 1024));
        }
        if (bytes >= 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f Mio", bytes / (1024.0 * 1024));
        }
        return bytes + " octets";
    }

    // ------------------------------------------------------------ comparaison

    private Runnable compareAction = () -> {
    };

    /** Déclencheur de comparaison (fourni par MainFrame, qui appelle l'API). */
    public void setCompareAction(Runnable action) {
        this.compareAction = action;
    }

    private void onCompare() {
        compareAction.run();
    }

    public String leftCampaignId() {
        return (String) leftCampaign.getSelectedItem();
    }

    public String rightCampaignId() {
        return (String) rightCampaign.getSelectedItem();
    }

    /** Remplit le tableau de comparaison (lignes « métrique × campagne », avec unités). */
    public void showComparison(List<Map<String, Object>> rows, String left, String right) {
        comparisonLabel.setText("Comparaison " + left + " ↔ " + right);
        String[] columns = new String[]{"Métrique", shortName(left), shortName(right), "Unité"};
        comparisonModel.setDataVector(new Object[0][0], columns);
        for (Map<String, Object> row : rows) {
            String unit = String.valueOf(row.getOrDefault("unit", ""));
            comparisonModel.addRow(new Object[]{
                    row.get("label"),
                    Units.formatValue(row.get(left), unit),
                    Units.formatValue(row.get(right), unit),
                    unit});
        }
    }

    /** Nom de campagne raccourci pour les en-têtes de tableau. */
    private static String shortName(String campaignId) {
        if (campaignId == null) {
            return "?";
        }
        return campaignId.length() > 20 ? campaignId.substring(0, 19) + "…" : campaignId;
    }
}
