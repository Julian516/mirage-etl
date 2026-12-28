package fr.mirage.server.orchestration;

import fr.mirage.common.io.JsonSupport;
import fr.mirage.common.model.CampaignMetadata;
import fr.mirage.server.config.OrchestrationProperties;
import fr.mirage.server.etl.CampaignScanService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pilotage des campagnes MIRAGE : création d'une campagne et soumission des
 * étapes génération → tri → crackage → rapport.
 *
 * <p>Mode {@code slurm} : exécute les scripts réels du cluster
 * ({@code scripts/submit-*.sh}) — ils créent la campagne, valident les
 * paramètres, enchaînent les statuts et soumettent via {@code sbatch}.
 *
 * <p>Mode {@code simulation} (défaut, développement) : mêmes sorties que les
 * scripts (répertoire de campagne, metadata.json, charset.txt, statuts,
 * slurm-{etape}-id) avec des identifiants de jobs fictifs — la chaîne
 * complète est testable sans cluster. Les vérifications de statut entre
 * étapes (propres aux scripts du cluster) ne sont pas appliquées.
 */
@Service
public class OrchestrationService {

    private static final Logger log = LoggerFactory.getLogger(OrchestrationService.class);

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    /** Paramètres de création d'une campagne (étape génération). */
    public record CampaignRequest(
            String profile,
            String algorithm,
            String charset,
            Integer minLength,
            Integer maxLength,
            Integer index,
            Integer chainLength,
            Long chainsPerWorker,
            Integer threads,
            Integer workers,
            String timeLimit) {

        /** Profil normalisé (rcng-extended par défaut). */
        public String profile() {
            return profile == null || profile.isBlank() ? "rcng-extended" : profile;
        }

        /** Le profil demandé est-il l'outil Rust « rainbow » ? */
        public boolean rainbow() {
            return "rainbow".equalsIgnoreCase(profile());
        }
    }

    /** Résultat d'une soumission d'étape. */
    public record StepResult(String campaignId, Long jobId, String message, boolean simulated) {
    }

    private final CampaignScanService scanService;
    private final OrchestrationProperties properties;

    /** Dérogations appliquées à chaud par l'application desktop. */
    public record OrchestrationOverrides(
            String mode,
            String scriptsDir,
            String binDir,
            String partition,
            String campaignsRoot) {
    }

    private final java.util.concurrent.atomic.AtomicReference<OrchestrationOverrides> overrides =
            new java.util.concurrent.atomic.AtomicReference<>();

    public OrchestrationService(CampaignScanService scanService, OrchestrationProperties properties) {
        this.scanService = scanService;
        this.properties = properties;
    }

    /** Applique (ou remplace) les dérogations venues de l'application desktop. */
    public void setOverrides(OrchestrationOverrides value) {
        overrides.set(value);
    }

    public OrchestrationOverrides overrides() {
        return overrides.get();
    }

    private OrchestrationOverrides current() {
        OrchestrationOverrides value = overrides.get();
        return value != null ? value : new OrchestrationOverrides(null, null, null, null, null);
    }

    /** Répertoire des campagnes pilotées (dérogation, sinon configuration). */
    public Path campaignsRoot() {
        String override = current().campaignsRoot();
        if (override != null && !override.isBlank()) {
            return Path.of(override).toAbsolutePath().normalize();
        }
        if (!properties.campaignsRoot().isBlank()) {
            return Path.of(properties.campaignsRoot()).toAbsolutePath().normalize();
        }
        return scanService.effectiveResultsRoot().toAbsolutePath().normalize().resolve("campaigns");
    }

    public boolean simulation() {
        String mode = current().mode();
        if (mode == null || mode.isBlank()) {
            return properties.simulation();
        }
        return !"slurm".equalsIgnoreCase(mode);
    }

    private String scriptsDir() {
        String override = current().scriptsDir();
        return override != null && !override.isBlank() ? override : properties.scriptsDir();
    }

    private String binDir() {
        String override = current().binDir();
        return override != null && !override.isBlank() ? override : properties.binDir();
    }

    private String partition() {
        String override = current().partition();
        return override != null && !override.isBlank() ? override : properties.partition();
    }

    /** Étape 1 : création de la campagne + soumission de la génération. */
    public StepResult generate(CampaignRequest request) throws IOException {
        validate(request);
        String timeLimit = resolveTimeLimit(request.timeLimit());
        if (simulation()) {
            return request.rainbow() ? simulateRainbowGenerate(request, timeLimit) : simulateGenerate(request, timeLimit);
        }
        String script = request.rainbow() ? rainbowScript() : script("submit-rainbow.sh");
        String output = run(List.of(
                        script,
                        request.algorithm(), request.charset(),
                        String.valueOf(request.minLength()), String.valueOf(request.maxLength()),
                        String.valueOf(request.index()), String.valueOf(request.chainLength()),
                        String.valueOf(request.chainsPerWorker()),
                        String.valueOf(request.threads()), String.valueOf(request.workers())),
                slurmEnv(timeLimit), properties.timeoutSeconds());
        String campaign = lineValue(output, "Campagne :");
        Long jobId = longValue(output, "Slurm ID :");
        if (campaign == null) {
            throw new IOException(script + " n'a pas retourné la campagne : " + output.strip());
        }
        scanService.invalidate(campaign);
        return new StepResult(campaign, jobId,
                "Campagne " + campaign + " créée (" + request.profile() + "), génération soumise — limite "
                        + timeLimit, false);
    }

    /** Étape 2 : tri des tables. */
    public StepResult sort(String campaignId, Integer threads, String timeLimit) throws IOException {
        Path dir = requireCampaign(campaignId);
        String resolvedLimit = resolveTimeLimit(timeLimit);
        if (simulation()) {
            return simulateStep(dir, campaignId, "sort", 90_100);
        }
        requireRcng(dir, "tri");
        List<String> command = new ArrayList<>(List.of(script("submit-rsort.sh"), dir.toString()));
        if (threads != null) {
            command.add(String.valueOf(threads));
        }
        Long jobId = longValue(run(command, slurmEnv(resolvedLimit), properties.timeoutSeconds()), "Slurm ID :");
        return new StepResult(campaignId, jobId, "Tri soumis — limite " + resolvedLimit, false);
    }

    /** Étape 3 : crackage du corpus. */
    public StepResult crack(String campaignId, String corpusPath, Integer threads, String timeLimit) throws IOException {
        Path dir = requireCampaign(campaignId);
        String resolvedLimit = resolveTimeLimit(timeLimit);
        String warning = corpusWarning(dir, corpusPath);
        if (simulation()) {
            return simulateStep(dir, campaignId, "crack", 90_200);
        }
        requireRcng(dir, "crackage");
        List<String> command = new ArrayList<>(List.of(script("submit-rcrack.sh"), dir.toString()));
        if (corpusPath != null && !corpusPath.isBlank()) {
            command.add(corpusPath);
            if (threads != null) {
                command.add(String.valueOf(threads));
            }
        }
        Long jobId = longValue(run(command, slurmEnv(resolvedLimit), properties.timeoutSeconds()), "Slurm ID :");
        return new StepResult(campaignId, jobId,
                "Crackage soumis — limite " + resolvedLimit + (warning.isEmpty() ? "" : " · " + warning), false);
    }

    /** Étape 4 : rapport (exécution directe côté cluster : check-campaign.py + merge-crack.py). */
    public StepResult report(String campaignId) throws IOException {
        Path dir = requireCampaign(campaignId);
        if (simulation()) {
            return new StepResult(campaignId, null,
                    "Rapport indisponible en simulation : exécuté directement sur le cluster "
                            + "(submit-report.sh → check-campaign.py + merge-crack.py)", true);
        }
        requireRcng(dir, "rapport");
        // Un rapport aboutissant à INVALID est un RÉSULTAT MÉTIER, pas une
        // erreur de transport : on récupère le code de sortie au lieu de
        // lever une exception (le statut est écrit dans les fichiers).
        CommandResult result = runAllowFailure(
                List.of(script("submit-report.sh"), dir.toString()),
                slurmEnv(properties.timeLimit()), Math.max(properties.timeoutSeconds(), 120));
        String status = lineValue(result.output(), "Statut   :");
        return new StepResult(campaignId, null,
                "Rapport terminé" + (status != null ? " : " + status : "")
                        + (result.exitCode() != 0 ? " (check-campaign.py exit " + result.exitCode() + ")" : ""),
                false);
    }

    /** Nettoyage des sorties du crackage (resoumission propre après interruption). */
    public List<String> clean(String campaignId) throws IOException {
        Path dir = requireCampaign(campaignId);
        Path crack = dir.resolve("crack");
        List<String> deleted = new ArrayList<>();
        if (Files.isDirectory(crack)) {
            try (var stream = Files.walk(crack)) {
                for (Path file : stream.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    if (Files.isRegularFile(file)) {
                        Files.delete(file);
                        deleted.add(dir.relativize(file).toString());
                    }
                }
            }
            // sous-dossiers vides (worker-*) de crack/
            try (var stream = Files.list(crack)) {
                for (Path entry : stream.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    if (Files.isDirectory(entry)) {
                        try {
                            Files.delete(entry);
                        } catch (java.nio.file.DirectoryNotEmptyException ignored) {
                            // dossier non vide : conservé
                        }
                    }
                }
            }
        }
        return deleted;
    }

    /**
     * Avertit si le corpus fourni ne correspond plus au checkpoint
     * enregistré (changement de corpus après une première tentative) : la
     * reprise --resume partirait d'un état incohérent.
     */
    private String corpusWarning(Path dir, String corpusPath) {
        if (corpusPath == null || corpusPath.isBlank()) {
            return "";
        }
        Path corpus = Path.of(corpusPath);
        if (!Files.isRegularFile(corpus)) {
            return "";
        }
        try {
            fr.mirage.common.model.CampaignMetadata metadata = fr.mirage.common.io.CampaignMetadataReader
                    .readIfPresent(dir).orElse(null);
            if (metadata == null || metadata.corpus() == null || metadata.corpus().sha256() == null) {
                return "";
            }
            String sha = sha256(corpus);
            if (!metadata.corpus().sha256().equalsIgnoreCase(sha)
                    && Files.isRegularFile(dir.resolve("crack/worker-0/results.csv.state"))) {
                return "le corpus ne correspond plus au checkpoint enregistré — pensez à nettoyer le crackage";
            }
        } catch (IOException e) {
            return "";
        }
        return "";
    }

    // ---------------------------------------------------------------- temps

    private static final java.util.regex.Pattern TIME_LIMIT =
            java.util.regex.Pattern.compile("^(\\d+-)?(\\d{1,2}):([0-5]\\d):([0-5]\\d)$");

    /** Plafond : 168 h (7 jours). */
    private static final long MAX_TIME_LIMIT_SECONDS = 168 * 3600L;

    /** Valide la limite demandée ou retourne la limite par défaut. */
    private String resolveTimeLimit(String requested) {
        if (requested == null || requested.isBlank()) {
            return properties.timeLimit();
        }
        String value = requested.trim();
        if (!TIME_LIMIT.matcher(value).matches()) {
            throw new IllegalArgumentException("Limite de temps invalide : " + requested
                    + " (format Slurm HH:MM:SS ou D-HH:MM:SS attendu)");
        }
        if (timeLimitSeconds(value) > MAX_TIME_LIMIT_SECONDS) {
            throw new IllegalArgumentException("Limite de temps au-delà du plafond (168 h) : " + requested);
        }
        return value;
    }

    static long timeLimitSeconds(String value) {
        String[] dayPart = value.split("-", 2);
        long days = 0;
        String time = value;
        if (dayPart.length == 2) {
            days = Long.parseLong(dayPart[0]);
            time = dayPart[1];
        }
        String[] parts = time.split(":");
        return days * 86400 + Long.parseLong(parts[0]) * 3600
                + Long.parseLong(parts[1]) * 60 + Long.parseLong(parts[2]);
    }

    private static String sha256(Path file) throws IOException {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            try (InputStream in = Files.newInputStream(file)) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest.digest()) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 indisponible", e);
        }
    }

    /** Script de génération du profil rainbow (Rust) — conventions à qualifier. */
    private String rainbowScript() {
        if (properties.rainbowGenScript().isBlank()) {
            throw new IllegalArgumentException(
                    "Profil rainbow (Rust) : script de génération à qualifier — renseignez "
                            + "mira-ge.orchestration.rainbow-gen-script (conventions du cluster attendues)");
        }
        return properties.rainbowGenScript();
    }

    /** Les étapes postérieures à la génération ne sont définies que pour rcng-extended. */
    private void requireRcng(Path dir, String step) throws IOException {
        if (fr.mirage.common.profile.ProfileDetector.detect(dir) == fr.mirage.common.profile.CampaignProfile.RAINBOW_RUST) {
            throw new IOException("Profil rainbow (Rust) : l'étape " + step
                    + " n'est pas encore qualifiée — chaîne définie pour rcng-extended");
        }
    }

    // ------------------------------------------------------------- simulation

    private StepResult simulateGenerate(CampaignRequest request, String timeLimit) throws IOException {
        Path root = campaignsRoot();
        Files.createDirectories(root);
        long number = nextCampaignNumber(root);
        String stamp = STAMP.format(Instant.now());
        String campaignId = "job-" + number + "_" + request.algorithm() + "_L" + request.chainLength()
                + "_M" + request.chainsPerWorker() + "_" + stamp;
        Path dir = root.resolve(campaignId);
        Files.createDirectory(dir);
        for (int i = 0; i < request.workers(); i++) {
            Files.createDirectory(dir.resolve("worker-" + i));
        }
        try (InputStream in = getClass().getResourceAsStream("/charset.txt")) {
            Files.copy(in, dir.resolve("charset.txt"));
        }
        long space = space(request.charset(), request.minLength(), request.maxLength());
        CampaignMetadata metadata = new CampaignMetadata(
                campaignId,
                OffsetDateTime.now(ZoneOffset.UTC),
                new CampaignMetadata.EngineInfo(null, null),
                new CampaignMetadata.BinariesSha256(null, null, null, null),
                request.algorithm(), request.charset(),
                request.minLength(), request.maxLength(), request.index(),
                space,
                request.chainLength(), request.chainsPerWorker(),
                request.chainsPerWorker() * request.workers(),
                request.threads(), request.workers(),
                "rank * chains_per_worker", true,
                properties.timeLimit(), properties.memoryLimitMib(),
                new CampaignMetadata.TelemetryInfo(true, properties.prometheus() == 1, properties.metricsInterval()),
                null,
                "distributed-per-table");
        JsonSupport.write(dir.resolve("metadata.json"), metadata);
        Files.writeString(dir.resolve("status"), "PREPARED\n");
        Files.writeString(dir.resolve("status-gen"), "PREPARED\n");
        long jobId = 90_000 + number;
        Files.writeString(dir.resolve("slurm-gen-id"), jobId + "\n");
        Files.writeString(dir.resolve("slurm-gen-" + jobId + ".out"),
                "[simulation] étape génération soumise — Slurm indisponible en développement\n");
        log.info("Campagne simulée créée : {}", campaignId);
        return new StepResult(campaignId, jobId,
                "Campagne " + campaignId + " créée (simulation), génération soumise"
                        + (space == 0 ? " — alphabet « " + request.charset() + " » inconnu, espace non calculé" : ""),
                true);
    }

    private StepResult simulateRainbowGenerate(CampaignRequest request, String timeLimit) throws IOException {
        Path root = campaignsRoot();
        Files.createDirectories(root);
        long number = nextCampaignNumber(root);
        String stamp = STAMP.format(Instant.now());
        String campaignId = "job-" + number + "_" + request.algorithm() + "_L" + request.chainLength()
                + "_M" + request.chainsPerWorker() + "_" + stamp;
        Path dir = root.resolve(campaignId);
        Files.createDirectory(dir);
        for (int i = 0; i < request.workers(); i++) {
            Files.createDirectory(dir.resolve("worker-" + i));
        }
        try (InputStream in = getClass().getResourceAsStream("/charset.txt")) {
            Files.copy(in, dir.resolve("charset.txt"));
        }
        // format du profil rainbow (Rust) à qualifier : marqueur « tool » posé,
        // champs connus conservés — la détection de profil s'appuie dessus
        com.fasterxml.jackson.databind.node.ObjectNode metadata =
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        metadata.put("campaign_id", campaignId);
        metadata.put("created_utc", OffsetDateTime.now(ZoneOffset.UTC).toString());
        metadata.put("algorithm", request.algorithm());
        metadata.put("charset", request.charset());
        metadata.put("plaintext_min", request.minLength());
        metadata.put("plaintext_max", request.maxLength());
        metadata.put("index", request.index());
        metadata.put("chain_length", request.chainLength());
        metadata.put("chains_per_worker", request.chainsPerWorker());
        metadata.put("workers", request.workers());
        metadata.put("tool", "rainbow");
        JsonSupport.write(dir.resolve("metadata.json"), metadata);
        Files.writeString(dir.resolve("status"), "PREPARED\n");
        Files.writeString(dir.resolve("status-gen"), "PREPARED\n");
        long jobId = 90_000 + number;
        Files.writeString(dir.resolve("slurm-gen-id"), jobId + "\n");
        Files.writeString(dir.resolve("slurm-gen-" + jobId + ".out"),
                "[simulation] profil rainbow (Rust) — génération soumise (conventions à qualifier)\n");
        log.info("Campagne simulée créée (profil rainbow) : {}", campaignId);
        return new StepResult(campaignId, jobId,
                "Campagne " + campaignId + " créée (simulation, profil rainbow) — les scripts de "
                        + "soumission du cluster restent à qualifier", true);
    }

    private StepResult simulateStep(Path dir, String campaignId, String step, int jobBase) throws IOException {
        long number = campaignNumber(campaignId);
        long jobId = jobBase + number;
        Files.writeString(dir.resolve("slurm-" + step + "-id"), jobId + "\n");
        Files.writeString(dir.resolve("status-" + step), "PREPARED\n");
        Files.writeString(dir.resolve("slurm-" + step + "-" + jobId + ".out"),
                "[simulation] étape " + step + " soumise — Slurm indisponible en développement\n");
        return new StepResult(campaignId, jobId,
                "Étape " + step + " soumise (simulation) — la vérification de statut est appliquée par le cluster", true);
    }

    // ----------------------------------------------------------- utilitaires

    private void validate(CampaignRequest request) {
        String profile = request.profile();
        if (!"rcng-extended".equals(profile) && !"rainbow".equals(profile)) {
            throw new IllegalArgumentException("Profil inconnu : " + profile + " (attendu : rcng-extended | rainbow)");
        }
        if (request.algorithm() == null || !request.algorithm().matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("Algorithme invalide : " + request.algorithm());
        }
        if (request.charset() == null || !request.charset().matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("Charset invalide : " + request.charset());
        }
        if (request.minLength() == null || request.maxLength() == null || request.minLength() < 1
                || request.minLength() > request.maxLength()) {
            throw new IllegalArgumentException("Longueurs invalides : " + request.minLength() + ".." + request.maxLength());
        }
        if (request.chainLength() == null || request.chainLength() < 1) {
            throw new IllegalArgumentException("Longueur de chaîne invalide : " + request.chainLength());
        }
        if (request.chainsPerWorker() == null || request.chainsPerWorker() < 1) {
            throw new IllegalArgumentException("Chaînes par worker invalides : " + request.chainsPerWorker());
        }
        if (request.workers() == null || request.workers() < 1 || request.workers() > properties.maxWorkers()) {
            throw new IllegalArgumentException("Workers hors limites (1.." + properties.maxWorkers() + ") : " + request.workers());
        }
        if (request.threads() == null || request.threads() < 1 || request.threads() > properties.maxThreads()) {
            throw new IllegalArgumentException("Threads hors limites (1.." + properties.maxThreads() + ") : " + request.threads());
        }
    }

    private Path requireCampaign(String campaignId) throws IOException {
        if (campaignId == null || !campaignId.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("Identifiant de campagne invalide : " + campaignId);
        }
        Path dir = campaignsRoot().resolve(campaignId).normalize();
        if (!dir.startsWith(campaignsRoot()) || !Files.isDirectory(dir)) {
            throw new IOException("Campagne inconnue : " + campaignId + " (racine : " + campaignsRoot() + ")");
        }
        return dir;
    }

    private String script(String name) {
        String dir = scriptsDir();
        if (dir.isBlank()) {
            throw new IllegalArgumentException(
                    "Mode slurm : répertoire des scripts requis (mira-ge.orchestration.scripts-dir "
                            + "ou fenêtre Connexion du desktop)");
        }
        return Path.of(dir, name).toString();
    }

    private Map<String, String> slurmEnv(String timeLimit) {
        Map<String, String> env = new HashMap<>(System.getenv());
        env.put("MIRAGE_ROOT", campaignsRoot().toString());
        if (!scriptsDir().isBlank()) {
            env.put("MIRAGE_SCRIPTS", scriptsDir());
        }
        if (!binDir().isBlank()) {
            env.put("MIRAGE_BIN_DIR", binDir());
        }
        env.put("MIRAGE_MEMORY_LIMIT_MIB", String.valueOf(properties.memoryLimitMib()));
        env.put("MIRAGE_TIME_LIMIT", timeLimit);
        env.put("MIRAGE_PARTITION", partition());
        env.put("MIRAGE_SLURM_MEM", properties.slurmMem());
        env.put("MIRAGE_MAX_WORKERS", String.valueOf(properties.maxWorkers()));
        env.put("MIRAGE_MAX_THREADS", String.valueOf(properties.maxThreads()));
        env.put("MIRAGE_PROMETHEUS", String.valueOf(properties.prometheus()));
        env.put("MIRAGE_METRICS_INTERVAL", String.valueOf(properties.metricsInterval()));
        return env;
    }

    /** Exécute une commande avec délai maximal et restitue la sortie. */
    private String run(List<String> command, Map<String, String> env, long timeoutSeconds) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().putAll(env);
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new IOException("commande introuvable : " + command.get(0));
        }
        byte[] buffer;
        try {
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IOException("délai dépassé (" + timeoutSeconds + " s) : " + command.get(0));
            }
            try (var in = process.getInputStream()) {
                buffer = in.readAllBytes();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("interrompu : " + command.get(0));
        }
        String output = new String(buffer, StandardCharsets.UTF_8);
        if (process.exitValue() != 0) {
            throw new IOException(command.get(0) + " a échoué (code " + process.exitValue() + ") : " + output.strip());
        }
        return output;
    }

    private record CommandResult(String output, int exitCode) {
    }

    /** Exécute une commande en tolérant un code de sortie non nul (résultat métier, ex. rapport INVALID). */
    private CommandResult runAllowFailure(List<String> command, Map<String, String> env, long timeoutSeconds)
            throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().putAll(env);
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new IOException("commande introuvable : " + command.get(0));
        }
        byte[] buffer;
        try {
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IOException("délai dépassé (" + timeoutSeconds + " s) : " + command.get(0));
            }
            try (var in = process.getInputStream()) {
                buffer = in.readAllBytes();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("interrompu : " + command.get(0));
        }
        return new CommandResult(new String(buffer, StandardCharsets.UTF_8), process.exitValue());
    }

    private static String lineValue(String output, String prefix) {
        for (String line : output.lines().toList()) {
            String trimmed = line.trim();
            if (trimmed.startsWith(prefix)) {
                return trimmed.substring(prefix.length()).trim();
            }
        }
        return null;
    }

    private static Long longValue(String output, String prefix) {
        String value = lineValue(output, prefix);
        if (value == null) {
            return null;
        }
        String first = value.split("\\s+")[0].replaceAll(";$", "");
        try {
            return Long.parseLong(first);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Prochain numéro de campagne (max des job-N_ existants + 1). */
    static long nextCampaignNumber(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return 1;
        }
        long max = 0;
        try (var stream = Files.list(root)) {
            for (Path path : stream.filter(Files::isDirectory).toList()) {
                Matcher matcher = Pattern.compile("^job-([0-9]+)($|_)").matcher(path.getFileName().toString());
                if (matcher.find()) {
                    max = Math.max(max, Long.parseLong(matcher.group(1)));
                }
            }
        }
        return max + 1;
    }

    static long campaignNumber(String campaignId) {
        Matcher matcher = Pattern.compile("^job-([0-9]+)").matcher(campaignId);
        return matcher.find() ? Long.parseLong(matcher.group(1)) : 0;
    }

    /** Espace étudié : somme |C|^l pour l dans [min..max] (0 si alphabet inconnu). */
    static long space(String charset, int min, int max) {
        try (InputStream in = OrchestrationService.class.getResourceAsStream("/charset.txt")) {
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Matcher matcher = Pattern.compile(
                    "(?m)^\\s*" + Pattern.quote(charset) + "\\s*=\\s*\\[([^\\]]*)\\]\\s*$").matcher(content);
            if (!matcher.find()) {
                return 0;
            }
            int size = matcher.group(1).length();
            BigInteger total = BigInteger.ZERO;
            for (int length = min; length <= max; length++) {
                total = total.add(BigInteger.valueOf(size).pow(length));
            }
            return total.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
        } catch (IOException e) {
            return 0;
        }
    }
}
