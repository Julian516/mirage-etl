# Validation — lot 09

Stratégie de validation du projet : tests unitaires sur les données
réelles, test fonctionnel de bout en bout du moteur ETL, tests
d'intégration Testcontainers sur de vraies bases, garde-fous de
performance et reprise sur erreur.

## Couches de test

| Couche | Tests | Où ils s'exécutent |
|---|---|---|
| Unitaires (common) | lecteurs, fusion « found gagne », contrôles qualité, analyses Hipparchus, artefacts Slurm — **sur les campagnes réelles de test-data/** | partout (`mvn test`) |
| Unitaires (server) | résolution des campagnes, fusion, orchestrateur (simulation), suivi Slurm simulé, ClickHouse indisponible | partout |
| Fonctionnel ETL | `EtlRoutesTest` : chaîne Camel complète extraction → validation → consolidation sur une campagne de référence, + campagne inconnue → résultat d'échec (pas d'exception) | partout (bases neutralisées dans le test) |
| Intégration | `PostgresRegistryIT`, `ClickHouseStoreIT` : vraies bases en conteneurs, migration Flyway, ingestion idempotente | environnements avec un démon Docker réel : CI, machine Linux native. **Docker Desktop (Windows) ne l'est pas** : le socket monté dans les conteneurs est un proxy CLI qui ne répond pas à l'API moteur — les IT se désactivent alors proprement (`disabledWithoutDocker`), sans échec |
| Performance | `PerformanceSmokeTest` : bornes larges (lecture de job-4 < 60 s, analyse < 30 s) contre les régressions accidentelles | partout |

## Reprise sur erreur couverte

- campagne inconnue → résultat d'échec ETL (route Camel, `onException`) ;
- fusion de workers désalignés (worker interrompu) → erreur explicite, pas
  de consolidation fausse ;
- ClickHouse indisponible → exception de ressource reprise par la route
  (relances puis échec enregistré) ; registre PostgreSQL indisponible →
  dégradation tolérée (historique perdu, traitement poursuivi) ;
- traversée de chemin refusée (`..`, chemins absolus) ;
- ingestion ClickHouse idempotente (`ReplacingMergeTree`).

## Exécution

```bash
mvn test          # unitaires + fonctionnel + performance (IT ignorés sans Docker)
# en CI / sur un hôte avec un vrai démon Docker :
mvn test          # les *IT s'exécutent en plus
```

Le workflow CI (lot 10) exécutera l'intégralité, IT inclus, sur un runner
avec Docker.

## État

80+ tests : unitaires (données réelles), fonctionnels ETL, intégration
(prêts pour la CI), performance, reprise sur erreur.
