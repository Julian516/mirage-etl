package fr.mirage.server.etl;

import fr.mirage.common.io.CampaignScanParser;
import fr.mirage.common.model.CampaignScan;
import fr.mirage.common.quality.ConsistencyChecker;
import fr.mirage.server.config.MirageProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Lecture d'une campagne à partir de la racine des résultats, avec contrôle
 * qualité systématique. Garde-fou : l'identifiant de campagne ne peut pas
 * sortir de la racine (pas de traversée de chemin).
 */
@Service
public class CampaignScanService {

    /** Durée de validité du cache de lecture (les campagnes sont immuables). */
    private static final long CACHE_TTL_MILLIS = 5 * 60_000L;

    private final MirageProperties properties;

    /**
     * Racine des résultats appliquée dynamiquement (champ « Chemin des
     * campagnes » de l'application desktop, {@code POST /api/config/results-root}).
     * Le chemin est celui vu par le backend (système de fichiers du master).
     */
    private final java.util.concurrent.atomic.AtomicReference<Path> resultsRootOverride =
            new java.util.concurrent.atomic.AtomicReference<>();

    /** Cache des lectures complètes (évite de refusionner les CSV à chaque requête). */
    private final Map<String, CacheEntry> cache = new java.util.concurrent.ConcurrentHashMap<>();

    private record CacheEntry(CampaignScan scan, long timestamp) {
    }

    public CampaignScanService(MirageProperties properties) {
        this.properties = properties;
    }

    /** Racine effectivement utilisée (dérogation dynamique ou configuration). */
    public Path effectiveResultsRoot() {
        Path override = resultsRootOverride.get();
        return override != null ? override : properties.resultsRoot();
    }

    /** Racine configurée (application.yml / variable d'environnement). */
    public Path configuredResultsRoot() {
        return properties.resultsRoot();
    }

    /** Applique (ou efface si vide) la dérogation de chemin des campagnes. */
    public void setResultsRootOverride(String path) throws IOException {
        if (path == null || path.isBlank()) {
            resultsRootOverride.set(null);
        } else {
            Path candidate = Path.of(path).toAbsolutePath().normalize();
            if (!Files.isDirectory(candidate)) {
                throw new IOException("Chemin de campagnes inexistant (vu par le backend) : " + candidate);
            }
            resultsRootOverride.set(candidate);
        }
        invalidateAll();
    }

    /** Invalide la lecture en cache d'une campagne (après un ETL par exemple). */
    public void invalidate(String campaignId) {
        cache.remove(campaignId);
    }

    /** Vide le cache (changement de racine). */
    public void invalidateAll() {
        cache.clear();
    }

    /** Résout l'identifiant d'une campagne vers son répertoire, sans sortir de la racine. */
    public Optional<Path> resolveCampaignDir(String campaignId) {
        if (campaignId == null || campaignId.isBlank() || campaignId.contains("..")) {
            return Optional.empty();
        }
        Path root = effectiveResultsRoot().toAbsolutePath().normalize();
        // la campagne peut être à la racine des résultats ou dans un
        // sous-répertoire de premier niveau (campaigns/, campaigns-audit/…)
        List<Path> bases = new ArrayList<>();
        bases.add(root);
        try (var stream = Files.list(root)) {
            stream.filter(Files::isDirectory).forEach(bases::add);
        } catch (IOException ignored) {
            // liste partielle : la racine reste candidate
        }
        for (Path base : bases) {
            Path candidate = base.resolve(campaignId).normalize();
            if (candidate.startsWith(root) && Files.isDirectory(candidate)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /** Lit intégralement une campagne et applique les contrôles qualité. */
    public CampaignScan scan(String campaignId) throws IOException {
        long now = System.currentTimeMillis();
        CacheEntry cached = cache.get(campaignId);
        if (cached != null && now - cached.timestamp() < CACHE_TTL_MILLIS) {
            return cached.scan();
        }
        Path dir = resolveCampaignDir(campaignId)
                .orElseThrow(() -> new IOException("Campagne inconnue : " + campaignId
                        + " (racine : " + effectiveResultsRoot() + ")"));
        CampaignScan parsed = CampaignScanParser.parse(dir);
        CampaignScan scan = parsed.withIssues(ConsistencyChecker.check(parsed));
        cache.put(campaignId, new CacheEntry(scan, now));
        return scan;
    }

    /** Liste les campagnes découvertes sous la racine des résultats. */
    public List<Path> listCampaigns() throws IOException {
        return fr.mirage.common.etl.CampaignLocator.findCampaigns(
                effectiveResultsRoot().toAbsolutePath().normalize(), 2);
    }
}
