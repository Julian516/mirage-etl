package fr.mirage.server.web;

/**
 * Nœud de l'arborescence d'une campagne (explorateur de données).
 */
public record FileNode(String name, String type, long size, java.util.List<FileNode> children) {
}
