package fr.mirage.server;

import fr.mirage.server.config.MirageProperties;
import fr.mirage.server.config.OrchestrationProperties;
import fr.mirage.server.config.SlurmProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * MIRAGE Server — point d'entrée unique du backend.
 *
 * <p>Héberge l'API REST des campagnes, le moteur ETL Apache Camel et
 * l'ingestion vers ClickHouse / PostgreSQL. Exécuté en conteneur Docker sur
 * le master du cluster ; le poste Windows s'y connecte à travers le tunnel
 * SSH ouvert par l'application desktop.
 */
@SpringBootApplication
@EnableConfigurationProperties({MirageProperties.class, SlurmProperties.class, OrchestrationProperties.class})
public class MirageServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(MirageServerApplication.class, args);
    }
}
