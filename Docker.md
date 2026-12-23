# Environnement de développement Docker

`compose.dev.yml` définit trois services :

| Service | Rôle | Ports |
|---|---|---|
| `dev` | JDK 21 Temurin + Maven 3.9, sources partagées dans `/workspace` | 8085 (API), 5005 (débogage) |
| `postgres` | Registre des campagnes et historique (base `mirage`) | 5432 |
| `clickhouse` | Stockage analytique des données scientifiques (base `mirage`) | 8123 (HTTP), 9000 (natif) |

Éléments importants :
- `.:/workspace` : partage les sources entre Windows et Docker.
- `maven-cache` : conserve les dépendances Maven entre les redémarrages.
- `pg-data` / `ch-data` : persistance des bases.
- 8085 : API REST Spring Boot ; 5005 : débogage Java à distance.

## Démarrage

```bash
docker compose -f compose.dev.yml up -d --build
```

Puis entre dans l'environnement Linux :

```bash
docker compose -f compose.dev.yml exec dev bash
```

Vérifications :

```bash
java -version
javac -version
mvn -version
pwd
ls -la
```

Pour quitter le terminal du conteneur, sans arrêter celui-ci : `exit`

## Compiler et tester

```bash
mvn clean compile   # compilation des trois modules
mvn test            # tests unitaires sur les données réelles de test-data/
```

Démonstration CLI de la chaîne de lecture :

```bash
mvn -q -pl mirage-server -am install -DskipTests
cd mirage-server && mvn -q compile exec:java -Dexec.mainClass=fr.mirage.server.Main
```

## Lancer le backend dans le conteneur

Le backend vit dans le conteneur `dev` : il survit aux fermetures de WSL
et correspond à l'architecture de production (image Docker exécutée sur le
master).

```bash
docker compose -f compose.dev.yml up -d          # dev + postgres + clickhouse + grafana
docker compose -f compose.dev.yml exec dev sh -c \
  'cd /workspace && (mvn -q -pl mirage-server -am install -DskipTests && mvn -q -pl mirage-server spring-boot:run) > /tmp/mirage-server.log 2>&1 &'
```

Ou, détaché (Windows PowerShell) :

```powershell
docker compose -f compose.dev.yml exec -d dev sh -c 'cd /workspace && (mvn -q -pl mirage-server -am install -DskipTests && mvn -q -pl mirage-server spring-boot:run) > /tmp/mirage-server.log 2>&1'
```

Vérification :

```bash
curl http://localhost:8085/api/health
```

L'ETL écrit ses sorties consolidées dans `etl-workspace/` (jamais dans
`test-data/` : les fichiers originaux restent intacts).

Les variables d'environnement du service `dev` pointent déjà sur `postgres`
et `clickhouse`. L'application desktop (Windows) joint le backend sur
`http://localhost:8085` (port publié par le conteneur) et peut changer le
chemin des campagnes directement depuis sa barre d'outils
(`POST /api/config/results-root`).

## Architecture

| Élément | Où | Rôle |
|---|---|---|
| MIRAGE Desktop (Swing) | PC Windows (local) | interface seule, aucune lecture de fichiers |
| mirage-server (Spring Boot + Camel) | conteneur Docker (PC en dev, master HPC en prod) | lit `/srv/cluster/results`, ETL, consolidation |
| PostgreSQL | conteneur Docker | registre des campagnes, historique |
| ClickHouse | conteneur Docker | données scientifiques (analyses, Grafana) |
| Grafana | conteneur Docker (port 3000) | dashboards (ClickHouse en dev, Prometheus du cluster en prod) |
| Tunnel SSH | processus local → master | `localhost:8085` = API du master, `localhost:3000` = Grafana du master |

## Remarque WSL

Si le CLI `docker` répond « could not be found in this WSL 2 distro »,
activer l'intégration de la distribution dans Docker Desktop :
**Settings → Resources → WSL Integration → Ubuntu → Apply & Restart**.
