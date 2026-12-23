package fr.mirage.desktop.ui;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Console d'exécution : journal horodaté des opérations (ETL, tunnel SSH,
 * requêtes).
 */
public class ConsolePanel extends JPanel {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final JTextArea area;

    public ConsolePanel() {
        super(new BorderLayout());
        area = new JTextArea();
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        area.setBackground(Color.BLACK);
        area.setForeground(Color.GREEN);
        area.setLineWrap(true);
        add(new JScrollPane(area), BorderLayout.CENTER);
    }

    /** Ajoute une ligne horodatée (sûr depuis n'importe quel thread). */
    public void log(String message) {
        Runnable append = () -> {
            area.append("[" + LocalTime.now().format(TIME) + "] " + message + System.lineSeparator());
            area.setCaretPosition(area.getDocument().getLength());
        };
        if (SwingUtilities.isEventDispatchThread()) {
            append.run();
        } else {
            SwingUtilities.invokeLater(append);
        }
    }
}
