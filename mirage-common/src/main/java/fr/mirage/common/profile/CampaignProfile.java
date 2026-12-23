package fr.mirage.common.profile;

import java.util.Locale;

/**
 * Profils des outils producteurs de campagnes MIRAGE.
 *
 * <p>Deux producteurs sont en service ou annoncés :
 * <ul>
 *   <li>{@link #RCNG_EXTENDED} : Rainbowcrack-ng-extended (branche audit),
 *       pipeline {@code rtgen → rtsort → rcrack} avec télémétrie
 *       JSON/Prometheus, scellements et rapports (voir le catalogue des
 *       données, {@code docs/CATALOGUE-DONNEES.md}) ;</li>
 *   <li>{@link #RAINBOW_RUST} : outil « rainbow » écrit en Rust, dont le
 *       format de sortie reste à qualifier ; le profil est prévu, ses
 *       lecteurs seront ajoutés dès que les premières campagnes seront
 *       disponibles.</li>
 * </ul>
 */
public enum CampaignProfile {

    RCNG_EXTENDED("rcng-extended", "Rainbowcrack-ng-extended (branche audit)"),
    RAINBOW_RUST("rainbow", "rainbow (Rust) — format à qualifier"),
    UNKNOWN("unknown", "Profil inconnu");

    private final String id;
    private final String description;

    CampaignProfile(String id, String description) {
        this.id = id;
        this.description = description;
    }

    /** Identifiant stable du profil (utilisé en base et dans les APIs). */
    public String id() {
        return id;
    }

    public String description() {
        return description;
    }

    public static CampaignProfile fromId(String id) {
        if (id == null) {
            return UNKNOWN;
        }
        for (CampaignProfile profile : values()) {
            if (profile.id.equals(id.trim().toLowerCase(Locale.ROOT))) {
                return profile;
            }
        }
        return UNKNOWN;
    }
}
