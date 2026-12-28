package fr.mirage.desktop.ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/**
 * Pilotage des campagnes : création d'une campagne (paramètres de
 * génération) puis soumission des étapes génération → tri → crackage →
 * rapport, avec récupération de l'identifiant Slurm de chaque étape.
 */
public class OrchestrationPanel extends JPanel {

    /** Paramètres de génération saisis par l'utilisateur. */
    public record GenerateParams(String profile, String algorithm, String charset, int minLength, int maxLength,
                                 int index, int chainLength, long chainsPerWorker,
                                 int threads, int workers, String timeLimit) {
    }

    /** Actions câblées par MainFrame. */
    public interface Actions {
        void generate(GenerateParams params);

        void sort(String campaignId, int threads, String timeLimit);

        void crack(String campaignId, String corpus, int threads, String timeLimit);

        void report(String campaignId);

        void clean(String campaignId);
    }

    private final JComboBox<String> profile = new JComboBox<>(new String[]{
            "Rainbowcrack-ng-extended (rtgen/rtsort/rcrack)",
            "rainbow (Rust) — format à qualifier"});
    private final JComboBox<String> algorithm = new JComboBox<>(new String[]{
            "sha256", "argon2idm256t6p1", "argon2idm4t2p1", "md5", "lm", "ntlm"});
    private final JComboBox<String> charset = new JComboBox<>(new String[]{
            "loweralpha", "loweralpha-numeric", "alpha", "numeric",
            "alpha-numeric", "alpha-numeric-symbol14", "all", "mirage-ab"});
    private final JSpinner minLength = new JSpinner(new SpinnerNumberModel(5, 1, 64, 1));
    private final JSpinner maxLength = new JSpinner(new SpinnerNumberModel(5, 1, 64, 1));
    private final JSpinner index = new JSpinner(new SpinnerNumberModel(0, 0, 9999, 1));
    private final JSpinner chainLength = new JSpinner(new SpinnerNumberModel(100, 1, 100000, 1));
    private final JSpinner chainsPerWorker = new JSpinner(new SpinnerNumberModel(700L, 1L, 100_000_000_000L, 100L));
    private final JSpinner threads = new JSpinner(new SpinnerNumberModel(4, 1, 64, 1));
    private final JSpinner workers = new JSpinner(new SpinnerNumberModel(7, 1, 256, 1));
    private final JTextField corpus = new JTextField(18);
    private final JComboBox<String> timeLimit = new JComboBox<>(new String[]{
            "30 min", "2 h", "4 h", "8 h", "16 h", "24 h", "48 h", "96 h", "128 h"});

    private final JLabel campaignLabel = new JLabel("Aucune campagne pilotée");
    private final JLabel genJobLabel = new JLabel("Génération : —");
    private final JLabel sortJobLabel = new JLabel("Tri : —");
    private final JLabel crackJobLabel = new JLabel("Crackage : —");
    private final JLabel reportLabel = new JLabel("Rapport : —");
    private final JLabel modeLabel = new JLabel("Mode : —");

    private Actions actions = new Actions() {
        @Override public void generate(GenerateParams params) { }
        @Override public void sort(String campaignId, int threads, String timeLimit) { }
        @Override public void crack(String campaignId, String corpus, int threads, String timeLimit) { }
        @Override public void report(String campaignId) { }
        @Override public void clean(String campaignId) { }
    };

    private String campaignId;

    public OrchestrationPanel() {
        super(new BorderLayout(8, 8));
        algorithm.setEditable(true);
        charset.setEditable(true);

        JPanel content = new JPanel(new GridBagLayout());
        content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 6, 4, 6);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridy = 0;
        c.gridx = 0;
        c.gridwidth = 3;
        JLabel title = new JLabel("Nouvelle campagne — génération");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        content.add(title, c);

        addFormRow(content, c, 1, "Profil (outil) :", profile);
        addFormRow(content, c, 2, "Algorithme :", algorithm);
        addFormRow(content, c, 3, "Alphabet :", charset);
        addFormRow(content, c, 4, "Longueur min :", minLength);
        addFormRow(content, c, 5, "Longueur max :", maxLength);
        addFormRow(content, c, 6, "Index :", index);
        addFormRow(content, c, 7, "Longueur de chaîne :", chainLength);
        addFormRow(content, c, 8, "Chaînes par worker :", chainsPerWorker);
        addFormRow(content, c, 9, "Threads par worker :", threads);
        addFormRow(content, c, 10, "Workers :", workers);
        addFormRow(content, c, 11, "Limite de temps :", timeLimit);
        timeLimit.setSelectedItem("24 h");
        timeLimit.setToolTipText("Limite Slurm de chaque étape (génération, tri, crackage) — "
                + "choisissez assez large pour le crackage argon2.");

        c.gridy = 12;
        c.gridx = 0;
        c.gridwidth = 3;
        JButton generate = bigButton("1. GÉNÉRER — créer la campagne et soumettre");
        generate.addActionListener(e -> actions.generate(readParams()));
        content.add(generate, c);

        c.gridy = 13;
        c.gridx = 0;
        c.gridwidth = 3;
        JLabel stepsTitle = new JLabel("Étapes suivantes (campagne courante)");
        stepsTitle.setFont(stepsTitle.getFont().deriveFont(Font.BOLD));
        content.add(stepsTitle, c);

        c.gridy = 14;
        content.add(campaignLabel, c);
        c.gridy = 15;
        JButton sort = bigButton("2. TRIER");
        sort.addActionListener(e -> actions.sort(campaignId, spinnerInt(threads), selectedTimeLimit()));
        content.add(sort, c);

        c.gridy = 16;
        c.gridwidth = 1;
        content.add(new JLabel("Corpus (fichier de cibles) :"), c);
        c.gridx = 1;
        c.gridwidth = 2;
        c.weightx = 1;
        corpus.setToolTipText("Chemin du corpus vu par le backend (ex. references.txt dans la campagne)");
        content.add(corpus, c);
        c.gridx = 0;
        c.weightx = 0;

        c.gridy = 17;
        c.gridwidth = 3;
        JButton crack = bigButton("3. CRACKER");
        crack.addActionListener(e -> actions.crack(campaignId, corpus.getText().trim(), spinnerInt(threads), selectedTimeLimit()));
        content.add(crack, c);

        c.gridy = 18;
        JButton report = bigButton("4. RAPPORT — finaliser (check + fusion)");
        report.addActionListener(e -> actions.report(campaignId));
        content.add(report, c);

        c.gridy = 19;
        JButton clean = new JButton("Nettoyer le crackage");
        clean.setToolTipText("Supprime les sorties du crackage (résultats, checkpoint, journaux) "
                + "pour resoumettre proprement après une interruption");
        clean.addActionListener(e -> actions.clean(campaignId));
        content.add(clean, c);

        c.gridy = 20;
        content.add(modeLabel, c);

        JPanel jobs = new JPanel(new FlowLayout(FlowLayout.LEFT));
        jobs.add(genJobLabel);
        jobs.add(new JLabel("  |  "));
        jobs.add(sortJobLabel);
        jobs.add(new JLabel("  |  "));
        jobs.add(crackJobLabel);
        jobs.add(new JLabel("  |  "));
        jobs.add(reportLabel);
        c.gridy = 21;
        content.add(jobs, c);

        add(content, BorderLayout.NORTH);
    }

    private void addFormRow(JPanel panel, GridBagConstraints c, int y, String label, java.awt.Component field) {
        c.gridy = y;
        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 0;
        panel.add(new JLabel(label), c);
        c.gridx = 1;
        c.gridwidth = 2;
        c.weightx = 1;
        panel.add(field, c);
        c.gridx = 0;
        c.weightx = 0;
    }

    private static JButton bigButton(String text) {
        JButton button = new JButton(text);
        button.setFont(button.getFont().deriveFont(Font.BOLD, 13f));
        return button;
    }

    private GenerateParams readParams() {
        return new GenerateParams(
                profile.getSelectedIndex() == 0 ? "rcng-extended" : "rainbow",
                (String) algorithm.getSelectedItem(),
                (String) charset.getSelectedItem(),
                spinnerInt(minLength), spinnerInt(maxLength), spinnerInt(index),
                spinnerInt(chainLength), spinnerLong(chainsPerWorker),
                spinnerInt(threads), spinnerInt(workers), selectedTimeLimit());
    }

    /** Valeur Slurm de la limite choisie (HH:MM:SS). */
    private String selectedTimeLimit() {
        return switch ((String) timeLimit.getSelectedItem()) {
            case "30 min" -> "00:30:00";
            case "2 h" -> "02:00:00";
            case "4 h" -> "04:00:00";
            case "8 h" -> "08:00:00";
            case "16 h" -> "16:00:00";
            case "48 h" -> "48:00:00";
            case "96 h" -> "96:00:00";
            case "128 h" -> "128:00:00";
            default -> "24:00:00";
        };
    }

    private static int spinnerInt(JSpinner spinner) {
        return ((Number) spinner.getValue()).intValue();
    }

    private static long spinnerLong(JSpinner spinner) {
        return ((Number) spinner.getValue()).longValue();
    }

    /** Affiche le mode courant (simulation / slurm) et la racine des campagnes. */
    public void showStatus(String mode, String campaignsRoot) {
        modeLabel.setText("Mode : " + mode + " — campagnes : " + campaignsRoot);
    }

    /** Fixe la campagne pilotée (après création ou sélection). */
    public void setCampaign(String campaignId) {
        this.campaignId = campaignId;
        campaignLabel.setText("Campagne : " + campaignId);
    }

    /** Enregistre le résultat d'une étape (identifiant de job, message). */
    public void showStepResult(String step, Long jobId, String message) {
        String label = jobId == null ? "—" : String.valueOf(jobId);
        switch (step) {
            case "gen" -> genJobLabel.setText("Génération : " + label);
            case "sort" -> sortJobLabel.setText("Tri : " + label);
            case "crack" -> crackJobLabel.setText("Crackage : " + label);
            case "report" -> reportLabel.setText("Rapport : " + message);
            default -> { /* étape inconnue */ }
        }
    }

    public void setActions(Actions actions) {
        this.actions = actions;
    }
}
