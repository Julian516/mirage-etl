package fr.mirage.server;

import java.io.IOException;
import java.util.*;
import java.nio.file.*;

public class CampaignScanner {
    private Path dir;

    public CampaignScanner(Path dir) {
        // Vérifier que le répertoire est valide
        Path candidate = dir;
        // [X] Vérifier que ce répertoire existe.
        if (!Files.isDirectory(candidate)) {throw new IllegalArgumentException("Invalid directory: " + candidate);}
        this.dir = candidate;
    }


    // [X] Lister uniquement ses sous-répertoires immédiats.
    // [X] Ignorer les fichiers ordinaires.
    public List<String> listSubDirectories() throws IOException {
        List<String> campaigns = new ArrayList<>();

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(this.dir)) {
            for (Path path : stream) {
                if (Files.isDirectory(path)) {
                    campaigns.add(path.getFileName().toString());
                }
            }
        }
        campaigns.sort(String.CASE_INSENSITIVE_ORDER);
        return campaigns;
    }
}
