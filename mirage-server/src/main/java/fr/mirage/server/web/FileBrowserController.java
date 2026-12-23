package fr.mirage.server.web;

import fr.mirage.server.etl.CampaignScanService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Explorateur de données : arborescence récursive et consultation des
 * fichiers (CSV, JSON, logs, métadonnées) d'une campagne.
 *
 * <p>Lecture seule, bornée : profondeur et volume limités, seuls les
 * fichiers texte sont prévisualisés, le chemin demandé ne peut pas sortir
 * du répertoire de la campagne.
 */
@RestController
@RequestMapping("/api/campaigns/{campaignId}")
public class FileBrowserController {

    private static final int MAX_DEPTH = 8;
    private static final int MAX_NODES = 5000;
    private static final long MAX_PREVIEW_BYTES = 2 * 1024 * 1024;
    private static final int MAX_PREVIEW_LINES = 2000;

    private static final Set<String> TEXT_EXTENSIONS = Set.of(
            "csv", "json", "log", "txt", "prom", "params", "integrity", "state",
            "argon2", "out", "err", "id", "lock");

    private static final Set<String> TEXT_NAMES = Set.of(
            "status", "status-gen", "status-sort", "status-crack", "status-report",
            "charset.txt", "references.txt", "slurm-gen-id", "slurm-sort-id", "slurm-crack-id");

    private final CampaignScanService scanService;

    public FileBrowserController(CampaignScanService scanService) {
        this.scanService = scanService;
    }

    /** Arborescence récursive de la campagne. */
    @GetMapping("/tree")
    public FileNode tree(@PathVariable String campaignId) {
        Path dir = campaignDir(campaignId);
        try {
            return buildTree(dir, dir, 0, new int[]{0});
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    /** Contenu prévisualisé d'un fichier texte de la campagne. */
    @GetMapping("/files/**")
    public Map<String, Object> file(@PathVariable String campaignId, HttpServletRequest request) {
        Path dir = campaignDir(campaignId);
        String relative = request.getRequestURI().substring(request.getRequestURI().indexOf("/files/") + "/files/".length());
        Path file = dir.resolve(UriUtils.decode(relative, StandardCharsets.UTF_8)).normalize();
        if (!file.startsWith(dir) || !Files.isRegularFile(file)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fichier introuvable : " + relative);
        }
        if (!isTextFile(file)) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Prévisualisation réservée aux fichiers texte : " + relative);
        }
        try {
            long size = Files.size(file);
            if (size > MAX_PREVIEW_BYTES) {
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                        "Fichier trop volumineux (" + size + " octets) : " + relative);
            }
            List<String> lines = Files.readAllLines(file);
            boolean truncated = lines.size() > MAX_PREVIEW_LINES;
            if (truncated) {
                lines = new ArrayList<>(lines.subList(0, MAX_PREVIEW_LINES));
            }
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("path", relative);
            view.put("size", size);
            view.put("lines", lines.size());
            view.put("truncated", truncated);
            view.put("content", lines);
            return view;
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    private Path campaignDir(String campaignId) {
        return scanService.resolveCampaignDir(campaignId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Campagne inconnue : " + campaignId));
    }

    private static FileNode buildTree(Path root, Path dir, int depth, int[] count) throws IOException {
        List<FileNode> children = new ArrayList<>();
        try (var stream = Files.list(dir)) {
            List<Path> entries = stream.sorted(Comparator
                    .comparing((Path p) -> !Files.isDirectory(p))
                    .thenComparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT))).toList();
            for (Path entry : entries) {
                if (++count[0] > MAX_NODES) {
                    break;
                }
                if (Files.isDirectory(entry)) {
                    FileNode child = depth + 1 <= MAX_DEPTH
                            ? buildTree(root, entry, depth + 1, count)
                            : new FileNode(entry.getFileName().toString(), "directory", 0, List.of());
                    children.add(child);
                } else {
                    long size;
                    try {
                        size = Files.size(entry);
                    } catch (IOException e) {
                        size = -1;
                    }
                    children.add(new FileNode(entry.getFileName().toString(), "file", size, List.of()));
                }
            }
        }
        long total = children.stream().mapToLong(FileNode::size).sum();
        return new FileNode(dir.getFileName().toString(), "directory", total, children);
    }

    private static boolean isTextFile(Path file) {
        String name = file.getFileName().toString();
        if (TEXT_NAMES.contains(name)) {
            return true;
        }
        int dot = name.lastIndexOf('.');
        return dot >= 0 && TEXT_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }
}
