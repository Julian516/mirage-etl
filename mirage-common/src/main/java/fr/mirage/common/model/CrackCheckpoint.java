package fr.mirage.common.model;

import java.util.List;

/**
 * Point de reprise du crackage — format {@code rt-corpus-v1} des fichiers
 * {@code results.csv.state}.
 *
 * <p>Structure observée :
 * <pre>
 * rt-corpus-v1
 * &lt;sha256 du corpus&gt;
 * &lt;4 compteurs séparés par des espaces&gt;
 * &lt;preuve 64-hex&gt;
 * &lt;preuve 64-hex&gt;
 * </pre>
 * La sémantique exacte des compteurs n'est pas documentée par le moteur ;
 * ils sont conservés à l'identique.
 */
public record CrackCheckpoint(
        String magic,
        String corpusSha256,
        List<Long> counters,
        List<String> proofs) {
}
