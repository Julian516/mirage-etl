package fr.mirage.common.model;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nom de table arc-en-ciel décodé.
 *
 * <p>Format :
 * {@code {algo}_{charset}#{min}-{max}_{index}_{len}x{chains}_{table}.start{start}.rt}
 * <br>Exemples :
 * <ul>
 *   <li>{@code sha256_mirage-ab#28-28_0_16x20000000_0.start0.rt}</li>
 *   <li>{@code argon2idm256t6p1_loweralpha#5-5_0_100x700_0.start0.rt}</li>
 * </ul>
 * Le charset peut contenir des tirets (ex. {@code mirage-ab}) : il est donc
 * délimité par le premier {@code #}.
 */
public record RtTableFile(
        String algorithm,
        String charset,
        int plainMin,
        int plainMax,
        int index,
        int chainLength,
        long chains,
        int tableIndex,
        long start,
        String fileName) {

    private static final Pattern PATTERN = Pattern.compile(
            "^(?<algo>[^_]+)_(?<charset>[^#]+)#(?<min>\\d+)-(?<max>\\d+)_"
            + "(?<index>\\d+)_(?<len>\\d+)x(?<chains>\\d+)_(?<table>\\d+)\\.start(?<start>\\d+)\\.rt$");

    /**
     * Décode un nom de fichier de table {@code .rt} (l'extension est requise).
     *
     * @throws IllegalArgumentException si le nom ne respecte pas le format
     */
    public static RtTableFile parse(String fileName) {
        Matcher matcher = PATTERN.matcher(fileName);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Nom de table non conforme : " + fileName);
        }
        return new RtTableFile(
                matcher.group("algo"),
                matcher.group("charset"),
                Integer.parseInt(matcher.group("min")),
                Integer.parseInt(matcher.group("max")),
                Integer.parseInt(matcher.group("index")),
                Integer.parseInt(matcher.group("len")),
                Long.parseLong(matcher.group("chains")),
                Integer.parseInt(matcher.group("table")),
                Long.parseLong(matcher.group("start")),
                fileName);
    }

    /** Nombre de chaînes de la table (égal à {@code chains}). */
    public long chainCount() {
        return chains;
    }
}
