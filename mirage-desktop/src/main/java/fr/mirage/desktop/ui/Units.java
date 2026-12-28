package fr.mirage.desktop.ui;

import java.text.DecimalFormat;
import java.util.Locale;

/**
 * Mise en forme des valeurs scientifiques pour l'affichage : unités
 * explicites, durées et tailles humanisées, jamais de notation
 * scientifique illisible.
 */
public final class Units {

    private static final DecimalFormat GROUPED = new DecimalFormat("#,##0.####", java.text.DecimalFormatSymbols.getInstance(Locale.ROOT));

    private Units() {
    }

    /**
     * Formate une valeur selon son unité déclarée par l'API
     * (ex. {@code "s/ligne"}, {@code "octets"}, {@code "%"}, {@code ""}).
     */
    public static Object formatValue(Object value, String unit) {
        if (value == null) {
            return "—";
        }
        if (value instanceof String text) {
            return "NaN".equals(text) ? "—" : text;
        }
        if (!(value instanceof Number number)) {
            return String.valueOf(value);
        }
        double d = number.doubleValue();
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            return "—";
        }
        String u = unit == null ? "" : unit;
        if (u.contains("%")) {
            return String.format(Locale.ROOT, "%.3f %%", d);
        }
        if (u.equals("octets")) {
            return humanBytes(d);
        }
        if (u.startsWith("s")) {
            // "s" ou "s/ligne"
            String suffix = u.equals("s") ? "s" : u.substring(1);
            return humanDuration(d) + suffix;
        }
        if (u.startsWith("o·s")) {
            String suffix = u.equals("o·s") ? "" : u.substring(3);
            return humanBytes(d) + "·s" + suffix;
        }
        // sans unité : nombre groupé, lisible
        return grouped(d);
    }

    /** Durée lisible : µs, ms, s, min ou h selon l'ordre de grandeur. */
    public static String humanDuration(double seconds) {
        if (Double.isNaN(seconds) || Double.isInfinite(seconds)) {
            return "—";
        }
        if (seconds < 0.000001) {
            return String.format(Locale.ROOT, "%.0f ns", seconds * 1e9);
        }
        if (seconds < 0.001) {
            return String.format(Locale.ROOT, "%.0f µs", seconds * 1e6);
        }
        if (seconds < 1) {
            return String.format(Locale.ROOT, "%.1f ms", seconds * 1e3);
        }
        if (seconds < 60) {
            return String.format(Locale.ROOT, "%.2f s", seconds);
        }
        if (seconds < 3600) {
            return String.format(Locale.ROOT, "%.1f min", seconds / 60);
        }
        if (seconds < 86400) {
            return String.format(Locale.ROOT, "%.2f h", seconds / 3600);
        }
        return String.format(Locale.ROOT, "%.2f j", seconds / 86400);
    }

    /** Taille lisible : octets, Kio, Mio, Gio, Tio. */
    public static String humanBytes(double bytes) {
        if (Double.isNaN(bytes) || Double.isInfinite(bytes) || bytes < 0) {
            return "—";
        }
        if (bytes < 1024) {
            return String.format(Locale.ROOT, "%.0f o", bytes);
        }
        String[] units = {"Kio", "Mio", "Gio", "Tio", "Pio"};
        double value = bytes;
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(Locale.ROOT, "%.2f %s", value, units[unit]);
    }

    /** Nombre groupé par milliers, sans notation scientifique jusqu'à 10¹⁵. */
    public static String grouped(double value) {
        if (Math.abs(value) >= 1e15) {
            return String.format(Locale.ROOT, "%.4e", value);
        }
        return GROUPED.format(value);
    }
}
