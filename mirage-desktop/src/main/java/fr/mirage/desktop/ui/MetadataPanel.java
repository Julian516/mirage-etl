package fr.mirage.desktop.ui;

import com.fasterxml.jackson.databind.JsonNode;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

/**
 * Métadonnées de la campagne : configuration (metadata.json) et exécution
 * des étapes, présentées en tableaux.
 */
public class MetadataPanel extends JPanel {

    private final DefaultTableModel configModel = new DefaultTableModel(new Object[]{"Propriété", "Valeur"}, 0);
    private final DefaultTableModel stepsModel = new DefaultTableModel(
            new Object[]{"Étape", "Statut", "Début", "Fin", "Durée (s)", "Code"}, 0);

    public MetadataPanel() {
        super(new BorderLayout());
        JTabbedPane tabs = new JTabbedPane();

        JTable configTable = new JTable(configModel);
        configTable.getColumnModel().getColumn(0).setPreferredWidth(220);
        configTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        tabs.addTab("Configuration", new JScrollPane(configTable));

        JTable stepsTable = new JTable(stepsModel);
        tabs.addTab("Étapes", new JScrollPane(stepsTable));

        add(tabs, BorderLayout.CENTER);
    }

    /** Remplit les tableaux depuis la réponse {@code /api/campaigns/{id}}. */
    public void showCampaign(JsonNode scan) {
        configModel.setRowCount(0);
        JsonNode metadata = scan.path("metadata");
        if (metadata.isObject()) {
            for (Map.Entry<String, String> entry : flatten(metadata).entrySet()) {
                configModel.addRow(new Object[]{entry.getKey(), entry.getValue()});
            }
        } else {
            configModel.addRow(new Object[]{"metadata.json", "absent"});
        }

        stepsModel.setRowCount(0);
        JsonNode executions = scan.path("executions");
        if (executions.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = executions.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                JsonNode record = entry.getValue();
                stepsModel.addRow(new Object[]{
                        entry.getKey(),
                        record.path("status").asText("—"),
                        record.path("started_utc").asText("—"),
                        record.path("finished_utc").asText("—"),
                        record.path("elapsed_seconds").isMissingNode()
                                ? "—" : String.format(java.util.Locale.ROOT, "%.2f", record.path("elapsed_seconds").asDouble()),
                        record.path("exit_code").isMissingNode() ? "—" : record.path("exit_code").asInt()});
            }
        }
    }

    /** Aplatit un objet JSON en propriétés lisibles (clés composées). */
    private static Map<String, String> flatten(JsonNode node) {
        Map<String, String> flat = new TreeMap<>();
        flattenInto("", node, flat);
        return flat;
    }

    private static void flattenInto(String prefix, JsonNode node, Map<String, String> flat) {
        if (node.isObject()) {
            node.fields().forEachRemaining(entry ->
                    flattenInto(prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey(),
                            entry.getValue(), flat));
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                flattenInto(prefix + "[" + i + "]", node.get(i), flat);
            }
        } else if (node.isNull()) {
            flat.put(prefix, "(null)");
        } else {
            flat.put(prefix, node.asText());
        }
    }
}
