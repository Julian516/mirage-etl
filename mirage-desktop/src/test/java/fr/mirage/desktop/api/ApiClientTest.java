package fr.mirage.desktop.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Client HTTP du desktop, testé contre un serveur HTTP embarqué (JDK)
 * servant les réponses réelles de l'API (formes JSON observées sur le
 * backend).
 */
class ApiClientTest {

    private HttpServer server;
    private ApiClient client;
    private final List<String> requests = new ArrayList<>();
    private final AtomicReference<String> response = new AtomicReference<>("{}");
    private int statusCode = 200;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
            byte[] body = response.get().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(statusCode, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        client = new ApiClient("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void litLaSanteDuBackend() throws Exception {
        response.set("{\"status\":\"UP\",\"time\":\"2026-12-23T12:00:00+01:00\","
                + "\"resultsRoot\":\"/srv/cluster/results\",\"postgres\":\"UP\",\"clickhouse\":\"UP\"}");
        JsonNode health = client.health();
        assertEquals("UP", health.path("status").asText());
        assertEquals("UP", health.path("clickhouse").asText());
        assertEquals("GET /api/health", requests.get(0));
    }

    @Test
    void litLaListeDesCampagnes() throws Exception {
        response.set("[{\"campaign_id\":\"job-4_sha256_L16_M20000000_20261213T125824Z\","
                + "\"profile\":\"rcng-extended\",\"algorithm\":\"sha256\",\"workers\":7,\"status\":\"VALIDATED\"}]");
        JsonNode campaigns = client.campaigns();
        assertEquals(1, campaigns.size());
        assertEquals("job-4_sha256_L16_M20000000_20261213T125824Z", campaigns.get(0).path("campaign_id").asText());
        assertEquals("sha256", campaigns.get(0).path("algorithm").asText());
    }

    @Test
    void litUneCampagneComplete() throws Exception {
        response.set("{\"campaignId\":\"job-5\",\"profile\":\"RCNG_EXTENDED\","
                + "\"workers\":[{\"name\":\"worker-0\",\"crackResults\":{\"rows\":16,\"found\":1,\"missing\":15}}],"
                + "\"executions\":{\"gen\":{\"status\":\"COMPLETED\",\"started_utc\":\"2026-12-13T13:45:36Z\","
                + "\"finished_utc\":\"2026-12-13T19:41:05Z\",\"elapsed_seconds\":21328.9,\"exit_code\":0}},"
                + "\"totalBytes\":21036681}");
        JsonNode scan = client.campaign("job-5");
        assertEquals(1, scan.path("workers").size());
        assertEquals(16, scan.path("workers").get(0).path("crackResults").path("rows").asLong());
        assertEquals("COMPLETED", scan.path("executions").path("gen").path("status").asText());
        assertTrue(requests.get(0).contains("/api/campaigns/job-5"));
    }

    @Test
    void litLArborescenceEtLesFichiers() throws Exception {
        response.set("{\"name\":\"job-5\",\"type\":\"directory\",\"size\":100,\"children\":["
                + "{\"name\":\"metadata.json\",\"type\":\"file\",\"size\":42,\"children\":[]}]}");
        JsonNode tree = client.tree("job-5");
        assertEquals("job-5", tree.path("name").asText());
        assertEquals(1, tree.path("children").size());

        response.set("{\"path\":\"worker-0/rtgen.log\",\"size\":524,\"lines\":19,\"truncated\":false,"
                + "\"content\":[\"hash routine: sha256\"]}");
        JsonNode file = client.file("job-5", "worker-0/rtgen.log");
        assertEquals("worker-0/rtgen.log", file.path("path").asText());
        assertEquals(1, file.path("content").size());
        assertFalse(file.path("truncated").asBoolean());
        assertTrue(requests.get(1).contains("/files/worker-0/rtgen.log"));
    }

    @Test
    void litLaQualiteEtLesResultats() throws Exception {
        response.set("{\"campaignId\":\"job-4\",\"total\":13,\"fail\":0,"
                + "\"issues\":[{\"id\":\"metadata.workers\",\"name\":\"nombre de workers déclaré\","
                + "\"severity\":\"OK\",\"detail\":\"workers=7\"}]}");
        JsonNode quality = client.quality("job-4");
        assertEquals(13, quality.path("total").asInt());
        assertEquals("OK", quality.path("issues").get(0).path("severity").asText());

        response.set("{\"byWorker\":{\"worker-0\":{\"rows\":100000,\"found\":60532,\"missing\":39468,\"foundPct\":60.532}},"
                + "\"merged\":{\"rows\":100000,\"found\":98028,\"missing\":1972,\"foundPct\":98.028},"
                + "\"mergeRule\":\"found-wins\"}");
        JsonNode results = client.results("job-4");
        assertEquals("found-wins", results.path("mergeRule").asText());
        assertEquals(98028, results.path("merged").path("found").asLong());
    }

    @Test
    void declencheLEtl() throws Exception {
        response.set("{\"campaignId\":\"job-4\",\"profile\":\"rcng-extended\",\"success\":true,"
                + "\"issueCount\":13,\"failCount\":0,\"message\":\"ETL terminé\"}");
        JsonNode result = client.runEtl("job-4");
        assertTrue(result.path("success").asBoolean());
        assertEquals(13, result.path("issueCount").asInt());
        assertTrue(requests.get(0).startsWith("POST /api/etl/run/job-4"));
    }

    @Test
    void signaleLesErreursHttp() {
        statusCode = 500;
        response.set("{\"error\":\"Internal Server Error\"}");
        ApiException exception = assertThrows(ApiException.class, () -> client.health());
        assertTrue(exception.getMessage().contains("HTTP 500"));
    }

    @Test
    void signaleUnBackendInjoignable() throws Exception {
        server.stop(0);
        // un port fermé : la connexion échoue
        ApiException exception = assertThrows(ApiException.class, () -> client.health());
        assertTrue(exception.getMessage().contains("Backend injoignable"));
    }
}
