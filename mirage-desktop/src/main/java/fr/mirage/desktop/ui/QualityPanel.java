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
import java.util.List;

/**
 * Contrôles qualité de la campagne : tableau des issues avec colorisation
 * par sévérité, et synthèse.
 */
public class QualityPanel extends JPanel {

    private final JLabel summary = new JLabel("Aucun contrôle exécuté");
    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"Sévérité", "Contrôle", "Détail"}, 0);

    public QualityPanel() {
        super(new BorderLayout());
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(summary);
        add(top, BorderLayout.NORTH);

        JTable table = new JTable(model) {
            @Override
            public Class<?> getColumnClass(int column) {
                return column == 0 ? String.class : String.class;
            }
        };
        table.getColumnModel().getColumn(0).setPreferredWidth(90);
        table.getColumnModel().getColumn(1).setPreferredWidth(300);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        add(new JScrollPane(table), BorderLayout.CENTER);
    }

    /** Remplit le tableau depuis la réponse {@code /quality}. */
    public void showQuality(JsonNode response) {
        model.setRowCount(0);
        int total = response.path("total").asInt(0);
        int fail = response.path("fail").asInt(0);
        summary.setText(total + " contrôle(s), " + fail + " échec(s)"
                + (fail > 0 ? " — CAMPAGNE NON VALIDE" : " — campagne cohérente"));

        List<JsonNode> issues = new ArrayList<>();
        response.path("issues").forEach(issues::add);
        issues.sort(Comparator.comparing(n -> {
            String severity = n.path("severity").asText();
            return switch (severity) {
                case "FAIL" -> 0;
                case "WARN" -> 1;
                case "SKIP" -> 2;
                default -> 3;
            };
        }));
        for (JsonNode issue : issues) {
            model.addRow(new Object[]{
                    issue.path("severity").asText(),
                    issue.path("name").asText(),
                    issue.path("detail").asText("")});
        }
    }
}
