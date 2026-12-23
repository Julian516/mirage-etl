package fr.mirage.common.stat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatSummaryTest {

    @Test
    void calculeLesDescriptives() {
        StatSummary stats = StatSummary.of(new double[]{2, 4, 4, 4, 5, 5, 7, 9});

        assertEquals(8, stats.n());
        assertEquals(2, stats.min(), 1e-9);
        assertEquals(9, stats.max(), 1e-9);
        assertEquals(5, stats.mean(), 1e-9);
        // variance d'échantillon (n − 1) : 32 / 7
        assertEquals(32.0 / 7, stats.variance(), 1e-9);
        assertEquals(Math.sqrt(32.0 / 7), stats.std(), 1e-9);
        assertEquals(4.5, stats.median(), 1e-9);
        assertEquals(4, stats.p25(), 1e-9);
        // percentile interpolé par Hipparchus : position 0,75 × 9 = 6,75 → 5 + 0,75 × (7 − 5)
        assertEquals(6.5, stats.p75(), 1e-9);
    }

    @Test
    void serieVideSansErreur() {
        assertEquals(StatSummary.EMPTY, StatSummary.of(new double[0]));
        assertEquals(StatSummary.EMPTY, StatSummary.of(new double[]{Double.NaN, Double.NaN}));
    }
}
