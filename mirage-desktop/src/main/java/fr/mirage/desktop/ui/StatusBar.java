package fr.mirage.desktop.ui;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;

/**
 * Barre d'état (bas de fenêtre) : campagne courante, tunnel SSH, état.
 */
public class StatusBar extends JPanel {

    private final JLabel campaignLabel = new JLabel("Aucune campagne sélectionnée");
    private final JLabel tunnelLabel = new JLabel("Tunnel SSH : —");
    private final JLabel stateLabel = new JLabel("Prêt");

    public StatusBar() {
        super(new BorderLayout(12, 0));
        setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        add(campaignLabel, BorderLayout.WEST);
        add(tunnelLabel, BorderLayout.CENTER);
        add(stateLabel, BorderLayout.EAST);
    }

    public void setCampaign(String campaignId) {
        campaignLabel.setText(campaignId == null ? "Aucune campagne sélectionnée" : "Campagne : " + campaignId);
    }

    public void setTunnel(String status) {
        tunnelLabel.setText("Tunnel SSH : " + status);
    }

    public void setState(String state) {
        stateLabel.setText(state);
    }
}
