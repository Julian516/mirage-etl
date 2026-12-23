package fr.mirage.desktop.ui;

import com.fasterxml.jackson.databind.JsonNode;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.function.Consumer;

/**
 * Suivi Slurm d'une campagne : jobs par étape (génération, tri, crackage),
 * état en direct (squeue/sacct) quand le cluster est joignable, sinon état
 * issu des fichiers de la campagne. Double-clic sur un job → sortie
 * {@code .out} dans l'onglet Fichier.
 */
public class SlurmPanel extends JPanel {

    private final JLabel header = new JLabel("Sélectionnez une campagne");
    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"Étape", "Job", "Définitif", "État", "Durée", "Code", "Sortie .out", "Erreur .err"}, 0);

    private Consumer<String> openFile = path -> {
    };
    private Runnable refreshAction = () -> {
    };

    public SlurmPanel() {
        super(new BorderLayout());

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(header);
        JButton refresh = new JButton("Actualiser l'état Slurm");
        refresh.addActionListener(e -> refreshAction.run());
        top.add(refresh);
        add(top, BorderLayout.NORTH);

        JTable table = new JTable(model);
        table.getColumnModel().getColumn(0).setPreferredWidth(70);
        table.getColumnModel().getColumn(1).setPreferredWidth(60);
        table.getColumnModel().getColumn(3).setPreferredWidth(120);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                if (event.getClickCount() == 2) {
                    int row = table.getSelectedRow();
                    if (row >= 0) {
                        openJobOutput(table.convertRowIndexToModel(row));
                    }
                }
            }
        });
        add(new JScrollPane(table), BorderLayout.CENTER);
    }

    /** Ouvre la sortie {@code .out} (repli {@code .err}) du job sélectionné. */
    private void openJobOutput(int modelRow) {
        String out = (String) model.getValueAt(modelRow, 6);
        String err = (String) model.getValueAt(modelRow, 7);
        String path = out != null ? out : err;
        if (path != null) {
            openFile.accept(path);
        }
    }

    /** Reconstruit le tableau depuis {@code /api/campaigns/{id}/slurm}. */
    public void showReport(JsonNode report) {
        model.setRowCount(0);
        header.setText(report.path("message").asText(""));
        boolean live = report.path("live").asBoolean(false);
        if (live) {
            header.setText(header.getText() + "  (en direct)");
        }
        for (JsonNode job : report.path("jobs")) {
            String state = job.path("state").isMissingNode() || job.path("state").isNull()
                    ? "—" : job.path("state").asText();
            String elapsed = job.path("elapsedSeconds").isMissingNode() || job.path("elapsedSeconds").isNull()
                    ? "—" : Units.humanDuration(job.path("elapsedSeconds").asDouble());
            String exitCode = job.path("exitCode").isMissingNode() || job.path("exitCode").isNull()
                    ? "—" : job.path("exitCode").asText();
            model.addRow(new Object[]{
                    job.path("step").asText(),
                    job.path("jobId").asLong(),
                    job.path("primary").asBoolean(false) ? "oui" : "",
                    state,
                    elapsed,
                    exitCode,
                    job.path("outFile").isNull() ? null : job.path("outFile").asText(),
                    job.path("errFile").isNull() ? null : job.path("errFile").asText()});
        }
    }

    /** Reçoit le chemin du fichier à ouvrir (câblé par MainFrame). */
    public void setOpenFile(Consumer<String> openFile) {
        this.openFile = openFile;
    }

    /** Déclencheur d'actualisation (câblé par MainFrame). */
    public void setRefreshAction(Runnable refreshAction) {
        this.refreshAction = refreshAction;
    }
}
