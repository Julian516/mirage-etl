package fr.mirage.common.profile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Détecte le profil producteur d'une campagne à partir des fichiers présents.
 *
 * <p>Détection actuelle (frugale, sans dépendance) :
 * <ul>
 *   <li>un {@code metadata.json} contenant les marqueurs du moteur rcng
 *       ({@code binaries_sha256}, {@code crack_mode}) →
 *       {@link CampaignProfile#RCNG_EXTENDED} ;</li>
 *   <li>un {@code metadata.json} mentionnant l'outil Rust →
 *       {@link CampaignProfile#RAINBOW_RUST} ;</li>
 *   <li>sinon → {@link CampaignProfile#UNKNOWN}.</li>
 * </ul>
 */
public final class ProfileDetector {

    private ProfileDetector() {
    }

    public static CampaignProfile detect(Path campaignDir) {
        Path metadata = campaignDir.resolve("metadata.json");
        if (!Files.isRegularFile(metadata)) {
            return CampaignProfile.UNKNOWN;
        }
        try {
            String raw = Files.readString(metadata);
            if (raw.contains("binaries_sha256") || raw.contains("crack_mode")
                    || raw.contains("start_chain_rule")) {
                return CampaignProfile.RCNG_EXTENDED;
            }
            if (raw.toLowerCase().contains("rust") || raw.toLowerCase().contains("rainbow")) {
                return CampaignProfile.RAINBOW_RUST;
            }
            return CampaignProfile.UNKNOWN;
        } catch (IOException e) {
            return CampaignProfile.UNKNOWN;
        }
    }
}
