package fr.mirage.common.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RtTableFileTest {

    @Test
    void decodeUnNomSha256() {
        RtTableFile table = RtTableFile.parse("sha256_mirage-ab#28-28_0_16x20000000_0.start0.rt");
        assertEquals("sha256", table.algorithm());
        assertEquals("mirage-ab", table.charset());
        assertEquals(28, table.plainMin());
        assertEquals(28, table.plainMax());
        assertEquals(0, table.index());
        assertEquals(16, table.chainLength());
        assertEquals(20_000_000L, table.chains());
        assertEquals(0, table.tableIndex());
        assertEquals(0, table.start());
    }

    @Test
    void decodeUnNomArgon2() {
        RtTableFile table = RtTableFile.parse("argon2idm256t6p1_loweralpha#5-5_0_100x700_0.start4200.rt");
        assertEquals("argon2idm256t6p1", table.algorithm());
        assertEquals("loweralpha", table.charset());
        assertEquals(5, table.plainMin());
        assertEquals(100, table.chainLength());
        assertEquals(700L, table.chains());
        assertEquals(4200, table.start());
    }

    @Test
    void decodeUnNomDeWorkerIntermediaire() {
        RtTableFile table = RtTableFile.parse("sha256_mirage-ab#28-28_0_16x20000000_0.start120000000.rt");
        assertEquals(120_000_000L, table.start());
    }

    @Test
    void rejetteLesNomsNonConformes() {
        assertThrows(IllegalArgumentException.class, () -> RtTableFile.parse("resultats.csv"));
        assertThrows(IllegalArgumentException.class,
                () -> RtTableFile.parse("sha256_mirage-ab#28-28_0_16x20000000_0.start0.rt.integrity"));
    }
}
