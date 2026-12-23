package fr.mirage.common.slurm;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlurmOutputParsersTest {

    @Test
    void litLaFileDAttente() {
        Map<Long, String> states = SqueueOutputParser.parse("""
                197|RUNNING
                199|PENDING
                """);
        assertEquals(2, states.size());
        assertEquals("RUNNING", states.get(197L));
        assertEquals("PENDING", states.get(199L));
        assertTrue(SqueueOutputParser.parse("").isEmpty(),
                "squeue sans résultat (jobs terminés) → table vide");
    }

    @Test
    void litLaComptabiliteSacct() {
        Map<Long, SacctOutputParser.SacctEntry> entries = SacctOutputParser.parse("""
                197|COMPLETED|00:12:34|0:0
                197.batch|COMPLETED|00:12:34|0:0
                199|FAILED|1-02:03:04|2:0
                200|RUNNING|00:05:00|
                """);
        assertEquals(3, entries.size(), "les sous-étapes (.batch) sont ignorées");

        SacctOutputParser.SacctEntry job197 = entries.get(197L);
        assertEquals("COMPLETED", job197.state());
        assertEquals(754.0, job197.elapsedSeconds(), 1e-9);
        assertEquals(0, job197.exitCode());

        SacctOutputParser.SacctEntry job199 = entries.get(199L);
        assertEquals("FAILED", job199.state());
        assertEquals(93784.0, job199.elapsedSeconds(), 1e-9);
        assertEquals(2, job199.exitCode());

        assertEquals(300.0, entries.get(200L).elapsedSeconds(), 1e-9);
        assertTrue(entries.get(200L).exitCode() == null, "code absent → null");
    }

    @Test
    void convertitLesDureesSlurm() {
        assertEquals(754.0, SacctOutputParser.parseElapsed("00:12:34"), 1e-9);
        assertEquals(93784.0, SacctOutputParser.parseElapsed("1-02:03:04"), 1e-9);
        assertEquals(90.0, SacctOutputParser.parseElapsed("01:30"), 1e-9);
        assertEquals(7.0, SacctOutputParser.parseElapsed("00:07"), 1e-9);
        assertTrue(SacctOutputParser.parseElapsed("") == null);
        assertTrue(SacctOutputParser.parseElapsed("INCONNU") == null);
    }
}
