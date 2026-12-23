package fr.mirage.server;

/**
 * Types de fichiers rencontrés dans les campagnes MIRAGE.
 * (Étendu avec les artefacts réels qualifiés dans docs/CATALOGUE-DONNEES.md.)
 */
public enum FileType {
    CSV,
    JSON,
    LOG,
    RT,
    TXT,
    PROM,
    BIN,
    PARAMS,
    INTEGRITY,
    ARGON2,
    STATE,
    LOCK,
    OUT,
    ERR,
    ID,
    OTHER
}
