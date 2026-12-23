package fr.mirage.desktop.ui;

import com.fasterxml.jackson.databind.JsonNode;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.Font;

/**
 * Consultation d'un fichier texte de la campagne (CSV, JSON, logs,
 * métadonnées) — aperçu borné fourni par l'API.
 */
public class FilePreviewPanel extends JPanel {

    private final JLabel header = new JLabel("Sélectionnez un fichier dans l'arborescence");
    private final JTextArea area = new JTextArea();

    public FilePreviewPanel() {
        super(new BorderLayout());
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        add(header, BorderLayout.NORTH);
        add(new JScrollPane(area), BorderLayout.CENTER);
    }

    public void showFile(JsonNode response) {
        String path = response.path("path").asText("?");
        long size = response.path("size").asLong(0);
        int lines = response.path("lines").asInt(0);
        boolean truncated = response.path("truncated").asBoolean(false);
        header.setText(path + " — " + lines + " ligne(s), " + TreePanel.formatSize(size)
                + (truncated ? " (aperçu tronqué)" : ""));
        StringBuilder content = new StringBuilder();
        for (JsonNode line : response.path("content")) {
            content.append(line.asText()).append(System.lineSeparator());
        }
        area.setText(content.toString());
        area.setCaretPosition(0);
    }

    public void showError(String path, String message) {
        header.setText(path);
        area.setText(message);
    }
}
