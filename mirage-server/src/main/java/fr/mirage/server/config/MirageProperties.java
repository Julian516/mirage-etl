package fr.mirage.server.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.file.Path;

/**
 * Configuration applicative MIRAGE (préfixe {@code mirage}).
 */
@ConfigurationProperties(prefix = "mirage")
public record MirageProperties(
        /** Racine des résultats du cluster (lecture seule). */
        @DefaultValue("test-data") Path resultsRoot,
        /** Espace de travail ETL : sorties consolidées, journaux, files d'erreurs. */
        @DefaultValue("etl-workspace") Path workspace,
        Etl etl) {

    public MirageProperties {
        // chemins absolus : cohérents quel que soit le répertoire de travail,
        // et directement utilisables par l'application desktop
        resultsRoot = resultsRoot.toAbsolutePath().normalize();
        workspace = workspace.toAbsolutePath().normalize();
        if (etl == null) {
            etl = Etl.DEFAULTS;
        }
    }

    public record Etl(
            /** Ingestion ClickHouse activée. */
            @DefaultValue("true") boolean clickhouseEnabled,
            /** URL JDBC ClickHouse. */
            @DefaultValue("jdbc:clickhouse://localhost:8123/default") String clickhouseUrl,
            /** Utilisateur ClickHouse. */
            @DefaultValue("default") String clickhouseUser,
            /** Mot de passe ClickHouse. */
            @DefaultValue("") String clickhousePassword,
            /** Registre PostgreSQL activé. */
            @DefaultValue("true") boolean postgresEnabled,
            /** Découverte périodique des campagnes. */
            @DefaultValue("false") boolean discoveryEnabled,
            /** Période de découverte en secondes. */
            @DefaultValue("300") long discoveryIntervalSeconds) {

        /** Valeurs par défaut (les propriétés YAML prennent le relais si présentes). */
        public static final Etl DEFAULTS = new Etl(true,
                "jdbc:clickhouse://localhost:8123/default", "default", "", true, false, 300);
    }
}
