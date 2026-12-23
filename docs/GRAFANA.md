# Grafana — lot 07

Dashboards scientifiques MIRAGE, servis par un conteneur Grafana à côté du
backend et atteints depuis le poste Windows **par le même tunnel SSH** que
l'API.

## Architecture d'accès

```
PC Windows ── tunnel SSH ──> Master HPC
  navigateur → http://localhost:3000      (port local du tunnel)
  desktop    → http://localhost:8085      (API)

Master : grafana (3000) ──HTTP──> clickhouse (8123)
         mirage-server (8085)
```

En développement (tout en Docker Desktop sur le PC), les ports 3000/8085
sont publiés sur `127.0.0.1` : mêmes URL, sans tunnel.

> **Le Grafana du compose de dev est réservé au développement** : il sert à
> valider datasources, dashboards et requêtes sur les données locales.
> En production, aucun Grafana n'est embarqué dans la stack applicative :
> on utilise le Grafana hébergé sur le master du cluster, atteint par le
> même tunnel SSH. Les fichiers de provisionning (`grafana/provisioning/`,
> `grafana/dashboards/`) sont réutilisables tels quels sur le Grafana du
> cluster pour importer la datasource ClickHouse et les dashboards.

## Mise en place (compose.dev.yml)

- service `grafana` (image `grafana/grafana:11.4.0`), plugin
  `grafana-clickhouse-datasource`, accès anonyme en lecture (ouverture
  immédiate depuis le desktop), persistance `gf-data` ;
- provisionning automatique :
  - `grafana/provisioning/datasources/clickhouse.yml` — datasource
    `mirage-clickhouse` (HTTP 8123, base `mirage`) ;
  - `grafana/provisioning/dashboards/provider.yml` — dossier MIRAGE ;
  - `grafana/dashboards/campagnes-clickhouse.json` — dashboard
    « MIRAGE • Campagnes (ClickHouse) » (agrégats, trouvés par worker,
    exécutions, télémétrie).

## Dashboards

| Dashboard | Source | Contexte |
|---|---|---|
| MIRAGE • Campagnes (ClickHouse) | tables `mirage.*` (créé ici) | dev et prod |
| MIRAGE • Cassage rcrack | Prometheus `mirage-metrics` (déjà présent dans le dépôt) | prod — instantanés Prometheus du cluster |
| MIRAGE • Tri rtsort | Prometheus `mirage-metrics` (déjà présent) | prod — instantanés Prometheus du cluster |

Les dashboards rcrack/rtsort visent les métriques Prometheus natives du
cluster (`mirage_targets_total`, etc.) : ils seront provisionnés en
production avec la datasource `mirage-metrics` du cluster. En dev, ils ne
sont pas importés (pas de Prometheus local).

## Tunnel SSH

`SshTunnelService` transporte désormais **deux** redirections :

```
ssh -N -L 8085:localhost:8085 -L 3000:localhost:3000 user@master
```

Réglables dans la fenêtre « Connexion… » (ports locaux/distant Grafana) et
persistées dans `~/.mirage/desktop.properties`. Le bouton **Grafana** de la
barre d'outils du desktop ouvre le navigateur sur
`http://localhost:{port local Grafana}`.

## Vérification

```bash
curl http://localhost:3000/api/health                                    # Grafana UP
curl -u admin:mirage http://localhost:3000/api/datasources/uid/mirage-clickhouse/health
```

Accès : `http://localhost:3000` (admin/mirage) — dashboards → dossier MIRAGE.
