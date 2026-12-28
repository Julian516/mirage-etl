package fr.mirage.desktop.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UnitsTest {

    @Test
    void formateLesDureesSelonLOrdreDeGrandeur() {
        assertEquals("445 µs", Units.humanDuration(0.00044521331371));
        assertEquals("2 µs", Units.humanDuration(0.00000172));
        assertEquals("12.5 ms", Units.humanDuration(0.0125));
        assertEquals("44.52 s", Units.humanDuration(44.521331371));
        assertEquals("47.9 min", Units.humanDuration(2875.876));
        assertEquals("12.78 h", Units.humanDuration(46014.02));
    }

    @Test
    void formateLesTailles() {
        // 1024-based : 329 801 728 octets = 314,52 Mio
        assertEquals("314.52 Mio", Units.humanBytes(329801728.0));
        assertEquals("1.01 Gio", Units.humanBytes(1082970112.0));
        assertEquals("2.63 Gio", Units.humanBytes(2826428367.0));
        assertEquals("512 o", Units.humanBytes(512));
    }

    @Test
    void formateLesValeursAvecUnite() {
        // pourcentages (décimal : point, Locale.ROOT)
        assertEquals("98.028 %", Units.formatValue(98.028, "%"));
        // secondes par ligne → unité de durée adaptée
        assertEquals("445 µs/ligne", Units.formatValue(0.00044521331371, "s/ligne"));
        assertEquals("47.9 min/ligne", Units.formatValue(2875.876357049125, "s/ligne"));
        // octets
        assertEquals("314.52 Mio", Units.formatValue(329801728.0, "octets"));
        // produit temps × mémoire par ligne
        assertEquals("143.39 Kio·s/ligne", Units.formatValue(146832.1201901641, "o·s/ligne"));
        assertEquals("2.83 Tio·s/ligne", Units.formatValue(3114488140491.643, "o·s/ligne"));
        // sans unité : nombre groupé, pas de notation scientifique
        assertEquals("36.2673", Units.formatValue(36.26726, ""));
        assertEquals("3.626.726".replace('.', ','), Units.formatValue(3626726.0, ""));
        // valeurs absentes (ex. crackage interrompu : temps par ligne NaN)
        assertEquals("—", Units.formatValue(Double.NaN, "s"));
        assertEquals("—", Units.formatValue(null, "s"));
        assertEquals("—", Units.formatValue("NaN", "s"));
        assertEquals("—", Units.humanBytes(Double.NaN));
        assertEquals("—", Units.humanBytes(Double.POSITIVE_INFINITY));
        assertEquals("—", Units.humanDuration(Double.NaN));
        assertEquals("—", Units.humanDuration(Double.POSITIVE_INFINITY));
    }

    @Test
    void groupeLesGrandsNombres() {
        assertEquals("268.435.456".replace('.', ','), Units.grouped(268435456.0));
        assertEquals("217,109,128.18", Units.grouped(217109128.18));
    }
}
