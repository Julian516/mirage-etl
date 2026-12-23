package fr.mirage.desktop.ui;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;

/**
 * Fenêtre dédiée au pilotage : création d'une campagne et enchaînement
 * génération → tri → crackage → rapport. Séparée de la fenêtre principale
 * pour ne pas mélanger consultation et conduite d'expérimentations.
 */
public class PilotageDialog extends JDialog {

    public PilotageDialog(JFrame owner, OrchestrationPanel panel) {
        super(owner, "Pilotage — nouvelle campagne expérimentale", false);
        setLayout(new BorderLayout());
        add(panel, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton close = new JButton("Fermer");
        close.addActionListener(e -> setVisible(false));
        buttons.add(close);
        add(buttons, BorderLayout.SOUTH);

        pack();
        setSize(660, 760);
        setLocationRelativeTo(owner);
    }
}
