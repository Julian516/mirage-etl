package fr.mirage.server.etl;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * Routes ETL Apache Camel.
 *
 * <pre>
 * direct:etl.run         → extraction → validation → consolidation → ClickHouse → PostgreSQL
 * direct:campaigns.scan  → découverte des campagnes sous la racine des résultats
 * timer:mirage-discovery → découverte périodique (désactivée par défaut)
 * </pre>
 *
 * <p>Gestion des erreurs :
 * <ul>
 *   <li>erreurs de données (campagne inconnue, format) → résultat
 *       {@code FAILED} immédiat, sans nouvelle tentative ;</li>
 *   <li>indisponibilité des bases (SQL) → 2 nouvelles tentatives espacées de
 *       2 s, puis résultat {@code FAILED} (l'historique est enregistré si le
 *       registre est joignable) ;</li>
 *   <li>les fichiers d'origine ne sont jamais touchés — les erreurs de
 *       traitement sont journalisées dans l'espace de travail.</li>
 * </ul>
 */
@Component
public class EtlRoutes extends RouteBuilder {

    public static final String DIRECT_ETL_RUN = "direct:etl.run";
    public static final String DIRECT_CAMPAIGNS_SCAN = "direct:campaigns.scan";

    private static final Logger log = LoggerFactory.getLogger(EtlRoutes.class);

    private final ParseCampaignProcessor parseCampaignProcessor;
    private final CheckCampaignProcessor checkCampaignProcessor;
    private final ConsolidateProcessor consolidateProcessor;
    private final ClickHouseIngestProcessor clickHouseIngestProcessor;
    private final PostgresUpsertProcessor postgresUpsertProcessor;
    private final DiscoverCampaignsProcessor discoverCampaignsProcessor;

    public EtlRoutes(ParseCampaignProcessor parseCampaignProcessor,
                     CheckCampaignProcessor checkCampaignProcessor,
                     ConsolidateProcessor consolidateProcessor,
                     ClickHouseIngestProcessor clickHouseIngestProcessor,
                     PostgresUpsertProcessor postgresUpsertProcessor,
                     DiscoverCampaignsProcessor discoverCampaignsProcessor) {
        this.parseCampaignProcessor = parseCampaignProcessor;
        this.checkCampaignProcessor = checkCampaignProcessor;
        this.consolidateProcessor = consolidateProcessor;
        this.clickHouseIngestProcessor = clickHouseIngestProcessor;
        this.postgresUpsertProcessor = postgresUpsertProcessor;
        this.discoverCampaignsProcessor = discoverCampaignsProcessor;
    }

    @Override
    public void configure() {
        // Erreurs de données : pas de retentative, résultat d'échec immédiat.
        onException(IllegalArgumentException.class, IllegalStateException.class, java.io.IOException.class)
                .handled(true)
                .process(this::failureResult)
                .log("ETL en échec (données) : ${exception.message}");

        // Bases indisponibles : 2 tentatives espacées, puis échec enregistré.
        onException(DataAccessException.class, java.sql.SQLException.class)
                .maximumRedeliveries(2)
                .redeliveryDelay(2000)
                .handled(true)
                .process(this::failureResult)
                .log("ETL en échec (bases) : ${exception.message}");

        from(DIRECT_ETL_RUN)
                .routeId("etl-run")
                .log("ETL démarré pour ${header.campaignId}")
                .process(parseCampaignProcessor)
                .process(checkCampaignProcessor)
                .process(consolidateProcessor)
                .process(clickHouseIngestProcessor)
                .process(postgresUpsertProcessor)
                .log("ETL terminé pour ${body.campaignId}");

        from(DIRECT_CAMPAIGNS_SCAN)
                .routeId("campaigns-scan")
                .process(discoverCampaignsProcessor);

        from("timer:mirage-discovery?period=60000&delay=30000")
                .routeId("campaigns-discovery")
                .autoStartup("{{mirage.etl.discovery-enabled}}")
                .process(discoverCampaignsProcessor);
    }

    /** Construit un résultat d'échec à partir de l'exception en cours. */
    private void failureResult(Exchange exchange) {
        Exception exception = exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
        String campaignId = exchange.getMessage().getHeader(ParseCampaignProcessor.HEADER_CAMPAIGN_ID, String.class);
        String message = exception == null ? "erreur inconnue" : exception.getMessage();
        log.warn("Échec ETL pour {} : {}", campaignId, message);
        exchange.getMessage().setBody(EtlRunResult.failed(
                campaignId == null ? "?" : campaignId,
                message == null ? "erreur inconnue" : message));
    }
}
