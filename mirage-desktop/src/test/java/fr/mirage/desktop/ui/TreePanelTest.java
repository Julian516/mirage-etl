package fr.mirage.desktop.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import javax.swing.tree.DefaultMutableTreeNode;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Les chemins portés par l'arborescence doivent être relatifs à la
 * campagne (sans le préfixe du nom de la campagne) : c'est ce qu'attend
 * l'API {@code /files/**}.
 */
class TreePanelTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void lesCheminsSontRelatifsALaCampagne() throws Exception {
        JsonNode tree = MAPPER.readTree("""
                {"name":"job-5_argon2idm256t6p1_L100_M700_20261213T134535Z","type":"directory","size":100,
                 "children":[
                   {"name":"metadata.json","type":"file","size":42,"children":[]},
                   {"name":"worker-0","type":"directory","size":10,"children":[
                     {"name":"rtgen.log","type":"file","size":524,"children":[]},
                     {"name":"crack","type":"directory","size":1,"children":[
                       {"name":"results.csv","type":"file","size":77,"children":[]}]}]}]}
                """);

        DefaultMutableTreeNode root = TreePanel.buildNode(tree, null);
        assertEquals("", data(root).path(), "la racine porte un chemin vide");

        // les dossiers sont triés avant les fichiers
        DefaultMutableTreeNode worker = (DefaultMutableTreeNode) root.getChildAt(0);
        assertEquals("worker-0", data(worker).path());

        DefaultMutableTreeNode metadata = (DefaultMutableTreeNode) root.getChildAt(1);
        assertEquals("metadata.json", data(metadata).path());

        DefaultMutableTreeNode crack = (DefaultMutableTreeNode) worker.getChildAt(0);
        assertEquals("worker-0/crack", data(crack).path());

        DefaultMutableTreeNode rtgenLog = (DefaultMutableTreeNode) worker.getChildAt(1);
        assertEquals("worker-0/rtgen.log", data(rtgenLog).path());

        DefaultMutableTreeNode results = (DefaultMutableTreeNode) crack.getChildAt(0);
        assertEquals("worker-0/crack/results.csv", data(results).path());
    }

    private static TreePanel.TreeNodeData data(DefaultMutableTreeNode node) {
        return (TreePanel.TreeNodeData) node.getUserObject();
    }
}
