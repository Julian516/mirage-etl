package fr.mirage.desktop.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;

/**
 * Client HTTP du backend MIRAGE (API REST).
 *
 * <p>Le poste Windows dialogue avec le backend du master à travers le tunnel
 * SSH ouvert par {@link fr.mirage.desktop.ssh.SshTunnelService} : l'URL de
 * base pointe donc sur le port local redirigé (8085 par défaut).
 *
 * <p>Les réponses sont lues en {@link JsonNode} : tolérance aux évolutions de
 * schéma, sans modèle figé côté client.
 */
public class ApiClient {

    private final HttpClient http;
    private final String baseUrl;
    private final ObjectMapper mapper;

    private Consumer<String> logSink = line -> {
    };

    public ApiClient(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        this.mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    /** Redirige les journaux de requêtes (console d'exécution de l'application). */
    public void setLogSink(Consumer<String> logSink) {
        this.logSink = logSink;
    }

    public String baseUrl() {
        return baseUrl;
    }

    // ------------------------------------------------------------------ santé

    /** État de santé du backend et de ses dépendances. */
    public JsonNode health() throws ApiException {
        return get("/api/health");
    }

    // -------------------------------------------------------------- campagnes

    /** Liste des campagnes (registre PostgreSQL ou découverte à la volée). */
    public JsonNode campaigns() throws ApiException {
        return get("/api/campaigns");
    }

    /** Relance la découverte des campagnes. */
    public JsonNode refreshCampaigns() throws ApiException {
        return post("/api/campaigns/refresh", "");
    }

    /** Lecture complète d'une campagne (métadonnées, contrôles, consolidation). */
    public JsonNode campaign(String campaignId) throws ApiException {
        return get("/api/campaigns/" + encode(campaignId));
    }

    /** Arborescence récursive de la campagne. */
    public JsonNode tree(String campaignId) throws ApiException {
        return get("/api/campaigns/" + encode(campaignId) + "/tree");
    }

    /** Contenu prévisualisé d'un fichier texte de la campagne. */
    public JsonNode file(String campaignId, String relativePath) throws ApiException {
        return get("/api/campaigns/" + encode(campaignId) + "/files/" + encodePath(relativePath));
    }

    /** Contrôles qualité de la campagne. */
    public JsonNode quality(String campaignId) throws ApiException {
        return get("/api/campaigns/" + encode(campaignId) + "/quality");
    }

    /** Consolidation du crackage (workers + union « found gagne »). */
    public JsonNode results(String campaignId) throws ApiException {
        return get("/api/campaigns/" + encode(campaignId) + "/results");
    }

    /** Télémétrie des workers (génération, tri, crackage). */
    public JsonNode metrics(String campaignId) throws ApiException {
        return get("/api/campaigns/" + encode(campaignId) + "/metrics");
    }

    // -------------------------------------------------------------------- ETL

    /** Déclenche l'ETL complet d'une campagne (traitement synchrone côté serveur). */
    public JsonNode runEtl(String campaignId) throws ApiException {
        return post("/api/etl/run/" + encode(campaignId), "");
    }

    /** Historique des traitements. */
    public JsonNode etlRuns(String campaignId) throws ApiException {
        String query = campaignId == null || campaignId.isBlank()
                ? "/api/etl/runs"
                : "/api/etl/runs?campaign=" + encode(campaignId);
        return get(query);
    }

    /** Statistiques scientifiques complètes de la campagne. */
    public JsonNode statistics(String campaignId) throws ApiException {
        return get("/api/campaigns/" + encode(campaignId) + "/statistics");
    }

    /** Comparaison scientifique de deux campagnes. */
    public JsonNode compare(String leftCampaignId, String rightCampaignId) throws ApiException {
        return get("/api/analysis/compare?campaigns=" + encode(leftCampaignId) + "," + encode(rightCampaignId));
    }

    /** Suivi Slurm d'une campagne (jobs, états en direct si disponibles). */
    public JsonNode slurm(String campaignId) throws ApiException {
        return get("/api/campaigns/" + encode(campaignId) + "/slurm");
    }

    /** Mode courant du pilotage (simulation | slurm). */
    public JsonNode orchestrationStatus() throws ApiException {
        return get("/api/orchestration/status");
    }

    /** Crée une campagne et soumet la génération. */
    public JsonNode orchestrationGenerate(JsonNode params) throws ApiException {
        return post("/api/orchestration/generate", params.toString());
    }

    /** Soumet une étape (sort | crack | report) d'une campagne pilotée. */
    public JsonNode orchestrationStep(String campaignId, String step, JsonNode body) throws ApiException {
        return post("/api/orchestration/" + encode(campaignId) + "/" + step, body.toString());
    }

    /** Applique les dérogations de pilotage (mode, scripts, binaires, partition…). */
    public JsonNode setOrchestration(JsonNode body) throws ApiException {
        return post("/api/config/orchestration", body.toString());
    }

    /** Configuration du backend (chemin des campagnes, espace de travail…). */
    public JsonNode config() throws ApiException {
        return get("/api/config");
    }

    /** Change la racine des campagnes côté backend (chemin vu par le backend). */
    public JsonNode setResultsRoot(String path) throws ApiException {
        var body = mapper.createObjectNode().put("path", path == null ? "" : path);
        return post("/api/config/results-root", body.toString());
    }

    // ------------------------------------------------------------ HTTP brut

    private JsonNode get(String path) throws ApiException {
        return send(HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(600))
                .GET()
                .build(), path);
    }

    private JsonNode post(String path, String body) throws ApiException {
        return send(HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(600))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build(), path);
    }

    private JsonNode send(HttpRequest request, String path) throws ApiException {
        logSink.accept(request.method() + " " + path);
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 400) {
                throw new ApiException("HTTP " + response.statusCode() + " sur " + path + " : " + snippet(response.body()));
            }
            if (response.body() == null || response.body().isBlank()) {
                return mapper.createObjectNode();
            }
            return mapper.readTree(response.body());
        } catch (IOException e) {
            throw new ApiException("Backend injoignable (" + baseUrl + ") : " + e.getMessage()
                    + " — vérifiez le tunnel SSH et le service mirage-server", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException("Requête interrompue sur " + path, e);
        }
    }

    private static String snippet(String body) {
        String trimmed = body == null ? "" : body.trim();
        return trimmed.length() > 200 ? trimmed.substring(0, 200) + "…" : trimmed;
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Encode un chemin relatif segment par segment (les « / » restent des séparateurs). */
    private static String encodePath(String relativePath) {
        StringBuilder builder = new StringBuilder();
        for (String segment : relativePath.split("/")) {
            if (!segment.isEmpty()) {
                builder.append(encode(segment)).append('/');
            }
        }
        return builder.toString();
    }
}
