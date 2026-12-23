# MIRAGE ETL

Point d'entrée unique pour exploiter les campagnes expérimentales du
cluster HPC MIRAGE (tables arc-en-ciel) : de la récupération des données
brutes jusqu'à la production des résultats scientifiques — sans jamais
manipuler manuellement les fichiers, CSV et résultats des workers.

- **Qualification** des données réellement produites par le cluster
  (catalogue complet : formats, schémas, cohérence) ;
- **Exploration** : sélection par Job ID, arborescence récursive,
  consultation des métadonnées, CSV et journaux de chaque worker ;
- **Contrôle qualité** : intégrité, cohérence, fichiers manquants,
  compatibilité des schémas ;
- **ETL** (Apache Camel) : validation, consolidation (« found gagne »),
  normalisation, ingestion ;
- **Analyse scientifique** (Hipparchus) : statistiques descriptives,
  espace effectif, coût de cryptanalyse, compromis temps–mémoire,
  comparaison intercampagnes ;
- **Pilotage Slurm** : création de campagnes et enchaînement
  génération → tri → crackage → rapport, avec récupération des Job IDs ;
- **Visualisation** : application desktop Swing et dashboards Grafana.

Les fichiers originaux ne sont **jamais** modifiés.

## Architecture

```
┌─ PC Windows (local) ───────────────────────────┐
│  MIRAGE Desktop (Swing, .jar)  = l'interface   │
│  + tunnel SSH automatique au démarrage         │
└──────────────┬─────────────────────────────────┘
               │ HTTP sur localhost:8085 / :3000 (tunnel)
┌──────────────▼─────────────────────────────────┐
│  Master HPC — Docker                           │
│  mirage-server (Spring Boot + Camel)           │
│     → lit /srv/cluster/results/** (lecture)    │
│     → ETL, consolidation, pilotage Slurm       │
│  postgres    : registre des campagnes          │
│  clickhouse  : données scientifiques           │
│  grafana     : déjà hébergé sur le master      │
└────────────────────────────────────────────────┘
```

## Stack

Java 21 · Maven multi-module · Spring Boot · Apache Camel · Jackson ·
ClickHouse · PostgreSQL · Hipparchus · Swing · JFreeChart (à venir) ·
OpenSSH (tunnel) · JUnit / Testcontainers · Docker Compose · jpackage (à venir)

## Modules

| Module | Rôle |
|---|---|
| `mirage-common` | modèles des données MIRAGE, lecteurs, contrôles qualité, analyses Hipparchus, profils d'outils |
| `mirage-server` | backend Spring Boot : API REST, moteur ETL Camel, PostgreSQL/ClickHouse, suivi et pilotage Slurm |
| `mirage-desktop` | application Swing Windows : exploration, analyse, pilotage, tunnel SSH, ouverture Grafana |

Deux profils producteurs sont gérés : **Rainbowcrack-ng-extended** (branche
audit : rtgen/rtsort/rcrack + télémétrie) et **rainbow** (Rust, format à
qualifier).

## Démarrage rapide (développement)

```bash
docker compose -f compose.dev.yml up -d          # postgres + clickhouse + grafana
# backend (dans le conteneur de dev) :
docker compose -f compose.dev.yml exec -d dev sh -c \
  'cd /workspace && (mvn -q -pl mirage-server -am install -DskipTests \
   && mvn -q -pl mirage-server spring-boot:run) > /tmp/mirage-server.log 2>&1'

mvn -pl mirage-desktop -am package                # application desktop
java -jar mirage-desktop/target/mirage-desktop-0.1.0-SNAPSHOT.jar
```

- API : `http://localhost:8085` (ex. `GET /api/health`, `GET /api/campaigns`)
- Grafana : `http://localhost:3000` (admin/mirage) — dashboard
  « MIRAGE • Campagnes (ClickHouse) »
- Tests : `mvn test` (les tests d'intégration Testcontainers s'exécutent
  quand un démon Docker réel est disponible, CI par exemple)

## Déploiement sur le master (production)

Clone + build sur le master, déploiement manuel :

```bash
cd /srv/cluster/mirage
git clone https://github.com/Julian516/mirage-etl.git .
cp .env.example .env      # adapter chemins, mots de passe, partition…
./deploy.sh               # git pull + docker compose up -d --build
```

Image multi-étage non-root (`docker/prod.Dockerfile`), ports exposés
uniquement sur localhost du master (accès par tunnel SSH obligatoire).
Détails et checklist de première validation : `docs/DEPLOIEMENT-CLUSTER.md`.

## Documentation

- `docs/CATALOGUE-DONNEES.md` — catalogue des formats et schémas (lot 01)
- `docs/APPLICATION-DESKTOP.md` — application desktop (lot 05)
- `docs/ANALYSE-SCIENTIFIQUE.md` — moteur d'analyse Hipparchus (lot 06)
- `docs/GRAFANA.md` — dashboards et provisionning (lot 07)
- `docs/SLURM.md` — suivi et pilotage Slurm (lot 08)
- `docs/VALIDATION.md` — stratégie de tests (lot 09)
- `docs/DEPLOIEMENT-CLUSTER.md` — déploiement sur le master
- `Docker.md` — environnement de développement

## CI

Workflow GitHub Actions (`.github/workflows/ci.yml`) : build et tests
(unitaires, fonctionnels, intégration Testcontainers) à chaque push et
pull request. Les tests dépendant des données réelles du cluster
(`test-data/`, non versionnées) sont ignorés proprement en CI.
