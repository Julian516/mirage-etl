package fr.mirage.common.model;

/**
 * Configuration Argon2 d'une table — format {@code RCNG_ARGON2ID_V1} des
 * fichiers {@code *.rt.argon2} (profil argon2 uniquement).
 *
 * <p>Structure observée :
 * <pre>
 * RCNG_ARGON2ID_V1
 * algorithm=argon2idm256t6p1
 * m_kib=262144
 * t=6
 * p=1
 * version=19
 * salt=MIRAGE-TEST-0001
 * digest_bytes=32
 * </pre>
 */
public record Argon2TableConfig(
        String magic,
        String algorithm,
        long mKib,
        int t,
        int p,
        int version,
        String salt,
        int digestBytes) {
}
