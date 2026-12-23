package fr.mirage.desktop.ui;

import com.fasterxml.jackson.databind.JsonNode;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Résultats du crackage : synthèse de l'union « found gagne » et détail par
 * worker.
 */
public class ResultsPanel extends JPanel {

    private final JLabel summary = new JLabel("Aucune consolidation");
    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"Worker", "Lignes", "Trouvés", "Manquants", "%"}, 0);

    public ResultsPanel() {
        super(new BorderLayout());
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(summary);
        add(top, BorderLayout.NORTH);
        add(new JScrollPane(new JTable(model)), BorderLayout.CENTER);
    }

    /** Remplit le tableau depuis la réponse {@code /results}. */
    public void showResults(JsonNode response) {
        model.setRowCount(0);
        JsonNode merged = response.path("merged");
        if (merged.isMissingNode()) {
            summary.setText("Aucune consolidation (étape de crackage absente)");
            return;
        }
        long found = merged.path("found").asLong();
        long rows = merged.path("rows").asLong();
        double pct = rows == 0 ? 0 : 100.0 * found / rows;
        summary.setText(String.format(Locale.ROOT,
                "Union « %s » : %d/%d trouvés (%.3f %%) sur %d lignes",
                response.path("mergeRule").asText("?"), found, rows, pct, rows));

        List<Map.Entry<String, JsonNode>> workers = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> fields = response.path("byWorker").fields();
        fields.forEachRemaining(workers::add);
        workers.sort(Comparator.comparing(Map.Entry::getKey));
        for (Map.Entry<String, JsonNode> worker : workers) {
            JsonNode summaryNode = worker.getValue();
            model.addRow(new Object[]{
                    worker.getKey(),
                    summaryNode.path("rows").asLong(),
                    summaryNode.path("found").asLong(),
                    summaryNode.path("missing").asLong(),
                    String.format(Locale.ROOT, "%.3f", summaryNode.path("foundPct").asDouble())});
        }
    }
}
