package fr.mirage.common.io;

import fr.mirage.common.model.CampaignMetadata;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Lecture de {@code metadata.json} (Jackson).
 */
public final class CampaignMetadataReader {

    private CampaignMetadataReader() {
    }

    /** Lit le {@code metadata.json} du répertoire de campagne. */
    public static CampaignMetadata read(Path campaignDir) throws IOException {
        Path metadataPath = campaignDir.resolve("metadata.json");
        if (!Files.isRegularFile(metadataPath)) {
            throw new IOException("metadata.json introuvable dans " + campaignDir);
        }
        return JsonSupport.read(metadataPath, CampaignMetadata.class);
    }

    /** Lecture tolérante : {@link Optional#empty()} si le fichier est absent. */
    public static Optional<CampaignMetadata> readIfPresent(Path campaignDir) throws IOException {
        Path metadataPath = campaignDir.resolve("metadata.json");
        if (!Files.isRegularFile(metadataPath)) {
            return Optional.empty();
        }
        return Optional.of(JsonSupport.read(metadataPath, CampaignMetadata.class));
    }
}
