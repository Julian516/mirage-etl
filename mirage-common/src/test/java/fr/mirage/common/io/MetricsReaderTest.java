package fr.mirage.common.io;

import fr.mirage.common.TestDataPaths;
import fr.mirage.common.model.RunMetrics;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class MetricsReaderTest {

    private final Path sha = TestDataPaths.campaign(TestDataPaths.SHA_CAMPAIGN);

    @Test
    void litLaTelemetrieRtgen() throws Exception {
        RunMetrics metrics = MetricsReader.read(sha.resolve("worker-0").resolve("metrics.json"));

        assertEquals("rcng.run.v1", metrics.schema());
        assertEquals("rtgen", metrics.tool());
        assertEquals("success", metrics.status());
        assertEquals(0, metrics.exitCode());
        assertEquals(99.071745643, metrics.wallSeconds(), 1e-9);
        assertEquals(344_473_600L, metrics.peakRssBytes());
        assertEquals(5_368_709_120L, metrics.memoryLimitBytes());
        assertEquals(4, metrics.threadsRequested());

        // compteurs documentés
        assertEquals(20_000_000L, metrics.counter("chains_completed", -1L));
        assertEquals(300_000_000L, metrics.counter("hashes", -1L));
        assertEquals(152_617_507L, metrics.counter("revisits", -1L));
        assertEquals(167_382_493L, metrics.counter("unique_visited", -1L));

        // mesures de couverture
        assertEquals(0.62354837730526924, metrics.measurements().get("visited_fraction"), 1e-9);
        assertEquals(0.60472798720002174, metrics.measurements().get("hashed_fraction"), 1e-9);

        // débit
        assertNotNull(metrics.throughput());
        assertEquals("hashes", metrics.throughput().unit());
        assertEquals(300_000_000L, metrics.throughput().count());
        assertEquals(3_028_108.5495458487, metrics.throughput().perSecond(), 1e-6);
    }

    @Test
    void litLaTelemetrieRtsort() throws Exception {
        RunMetrics metrics = MetricsReader.read(sha.resolve("worker-0").resolve("sort-metrics.json"));

        assertEquals("rtsort", metrics.tool());
        assertEquals(20_000_000L, metrics.counter("records_input", -1L));
        assertEquals(20_000_000L, metrics.counter("records_published", -1L));
        assertEquals("sha256_mirage-ab#28-28_0_16x20000000_0.start0.rt", metrics.parameters().get("table"));
    }

    @Test
    void litLaTelemetrieRcrackAgregee() throws Exception {
        RunMetrics metrics = MetricsReader.read(sha.resolve("crack").resolve("metrics.json"));

        assertEquals("rcrack", metrics.tool());
        assertEquals(98_028L, metrics.counter("targets_found", -1L));
        assertEquals(100_000L, metrics.counter("targets_total", -1L));
        assertEquals(3_626_726L, metrics.counter("false_alarms", -1L));
        assertNotNull(metrics.merge());
        assertEquals(7, metrics.merge().workers());
        assertEquals("found-wins", metrics.merge().rule());
    }

    @Test
    void litLaTelemetrieRcrackDunWorker() throws Exception {
        RunMetrics metrics = MetricsReader.read(sha.resolve("crack").resolve("worker-0").resolve("metrics.json"));

        assertEquals(60_532L, metrics.counter("targets_found", -1L));
        assertEquals(519_284L, metrics.counter("false_alarms", -1L));
        assertEquals(100_000L, metrics.counter("rows_processed", -1L));
    }
}
