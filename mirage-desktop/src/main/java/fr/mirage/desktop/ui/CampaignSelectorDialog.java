package fr.mirage.desktop.ui;

import com.fasterxml.jackson.databind.JsonNode;
import fr.mirage.desktop.api.ApiClient;
import fr.mirage.desktop.api.ApiException;

import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Sélection d'une campagne par son Job ID (liste des campagnes découvertes,
 * complétée par saisie libre pour les identifiants non encore découverts).
 */
public class CampaignSelectorDialog extends JDialog {

    private final JComboBox<String> combo = new JComboBox<>();
    private Consumer<String> onSelected = id -> {
    };

    public CampaignSelectorDialog(JFrame owner, ApiClient api, ConsolePanel console) {
        super(owner, "Sélection d'une campagne", true);
        setLayout(new BorderLayout(8, 8));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(4, 4, 4, 4);
        constraints.anchor = GridBagConstraints.WEST;

        constraints.gridx = 0;
        constraints.gridy = 0;
        form.add(new JLabel("Job ID :"), constraints);

        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        combo.setEditable(true);
        form.add(combo, constraints);

        constraints.gridx = 0;
        constraints.gridy = 1;
        constraints.gridwidth = 2;
        JPanel buttons = new JPanel(new FlowLayoutCenter());
        javax.swing.JButton ok = new javax.swing.JButton("OK");
        javax.swing.JButton cancel = new javax.swing.JButton("Annuler");
        ok.addActionListener(e -> {
            Object selected = combo.getSelectedItem();
            if (selected != null && !selected.toString().isBlank()) {
                onSelected.accept(selected.toString().trim());
                dispose();
            }
        });
        cancel.addActionListener(e -> dispose());
        buttons.add(ok);
        buttons.add(cancel);
        form.add(buttons, constraints);
        add(form, BorderLayout.CENTER);

        // chargement de la liste en arrière-plan
        new Thread(() -> {
            try {
                JsonNode campaigns = api.campaigns();
                List<String> ids = new ArrayList<>();
                campaigns.forEach(node -> ids.add(node.path("campaign_id").asText()));
                javax.swing.SwingUtilities.invokeLater(() -> {
                    combo.removeAllItems();
                    ids.forEach(combo::addItem);
                    combo.setSelectedItem("");
                });
            } catch (ApiException e) {
                console.log("Liste des campagnes indisponible : " + e.getMessage());
                javax.swing.SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(this, e.getMessage(), "Campagnes indisponibles",
                                JOptionPane.WARNING_MESSAGE));
            }
        }, "mirage-campaigns-list").start();

        pack();
        setSize(Math.max(getWidth(), 460), getHeight());
        setLocationRelativeTo(owner);
    }

    public void setOnSelected(Consumer<String> onSelected) {
        this.onSelected = onSelected;
    }

    /** Petit gestionnaire centré (pas de dépendance à des classes internes). */
    private static class FlowLayoutCenter extends java.awt.FlowLayout {
        FlowLayoutCenter() {
            super(java.awt.FlowLayout.CENTER);
        }
    }
}
