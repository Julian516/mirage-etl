package fr.mirage.desktop.ui;

import com.fasterxml.jackson.databind.JsonNode;

import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Arborescence récursive d'une campagne (dossiers triés avant les fichiers,
 * tailles affichées).
 */
public class TreePanel extends javax.swing.JPanel {

    private final JTree tree;
    private Consumer<String> selectionListener = path -> {
    };

    public TreePanel() {
        super(new BorderLayout());
        tree = new JTree(new DefaultMutableTreeNode("Aucune campagne"));
        tree.setRootVisible(true);
        add(new JScrollPane(tree), BorderLayout.CENTER);
        tree.addTreeSelectionListener(event -> {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getLastSelectedPathComponent();
            if (node != null && node.getUserObject() instanceof TreeNodeData data && data.type().equals("file")) {
                selectionListener.accept(data.path());
            }
        });
    }

    /** Sélection d'un fichier (chemin relatif à la campagne) : notifie l'écouteur. */
    public void setSelectionListener(Consumer<String> listener) {
        this.selectionListener = listener;
    }

    /** Reconstruit l'arbre depuis la réponse {@code /tree} de l'API. */
    public void showTree(JsonNode rootNode) {
        DefaultMutableTreeNode root = buildNode(rootNode, null);
        tree.setModel(new DefaultTreeModel(root));
        for (int i = 0; i < Math.min(3, tree.getRowCount()); i++) {
            tree.expandRow(i);
        }
    }

    public void clear(String message) {
        tree.setModel(new DefaultTreeModel(new DefaultMutableTreeNode(message)));
    }

    /**
     * Construit un nœud. {@code parentPath} est le chemin relatif à la
     * campagne du parent ({@code null} pour la racine) : les chemins des
     * fichiers sont donc relatifs à la campagne (ex.
     * {@code worker-0/rtgen.log}) et directement exploitables par l'API.
     */
    static DefaultMutableTreeNode buildNode(JsonNode node, String parentPath) {
        String name = node.path("name").asText();
        String type = node.path("type").asText("file");
        long size = node.path("size").asLong(0);
        String path = parentPath == null ? "" : (parentPath.isEmpty() ? name : parentPath + "/" + name);
        String label = "file".equals(type) ? name + "  (" + formatSize(size) + ")" : name;
        DefaultMutableTreeNode treeNode = new DefaultMutableTreeNode(new TreeNodeData(name, type, path, size));

        JsonNode children = node.path("children");
        if (children.isArray() && !children.isEmpty()) {
            List<JsonNode> sorted = new ArrayList<>();
            children.forEach(sorted::add);
            sorted.sort(Comparator
                    .comparing((JsonNode n) -> !"directory".equals(n.path("type").asText()))
                    .thenComparing(n -> n.path("name").asText().toLowerCase()));
            for (JsonNode child : sorted) {
                treeNode.add(buildNode(child, path));
            }
        }
        return treeNode;
    }

    static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " o";
        }
        if (bytes < 1024 * 1024) {
            return String.format(java.util.Locale.ROOT, "%.1f Ko", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024 * 1024) {
            return String.format(java.util.Locale.ROOT, "%.1f Mo", bytes / (1024.0 * 1024));
        }
        return String.format(java.util.Locale.ROOT, "%.2f Go", bytes / (1024.0 * 1024 * 1024));
    }

    /** Données portées par chaque nœud de l'arbre. */
    public record TreeNodeData(String name, String type, String path, long size) {
        @Override
        public String toString() {
            return name;
        }
    }
}
