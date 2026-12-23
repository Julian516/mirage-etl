package fr.mirage.common.model;

/**
 * Paramètres d'une table — format {@code rcng-params-v1} des fichiers
 * {@code *.rt.params}.
 *
 * <p>Structure observée :
 * <pre>
 * rcng-params-v1
 * start=&lt;première chaîne&gt;
 * charset=&lt;sha256 de l'alphabet&gt;
 * </pre>
 */
public record TableParams(
        String magic,
        long start,
        String charsetFingerprint) {
}
