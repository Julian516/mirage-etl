package fr.mirage.common.model;

import java.util.List;

/**
 * Scellement d'une table triée — format {@code rt-seal-v2} des fichiers
 * {@code *.rt.integrity}.
 *
 * <p>Structure observée :
 * <pre>
 * rt-seal-v2
 * &lt;sha256&gt;
 * descriptor=&lt;algo&gt;_&lt;charset&gt;#&lt;min&gt;-&lt;max&gt;_&lt;index&gt;_&lt;len&gt;x&lt;chains&gt;
 * charset=&lt;sha256 de l'alphabet&gt;
 * -
 * &lt;preuve 64-hex&gt;
 * &lt;preuve 64-hex&gt;
 * </pre>
 */
public record TableSeal(
        String magic,
        String sealHash,
        String descriptor,
        String charsetFingerprint,
        List<String> proofs) {
}
