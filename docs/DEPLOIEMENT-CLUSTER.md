# Déploiement sur le master du cluster

Organisation retenue : **clone + build sur le master**, déploiement
déclenché **manuellement via SSH et `deploy.sh`** (pas de CD automatique).

## Une seule fois sur le master

```bash
mkdir -p /srv/cluster/mirage && cd /srv/cluster/mirage
git clone <url-du-depot> .
cp .env.example .env            # puis adapter : chemins, mots de passe, partition…
# copier les scripts du cluster (submit-*.sh, lib-mirage.sh, *.sbatch) :
#   ils vivent dans /srv/cluster/mirage/scripts (MIRAGE_ORCHESTRATION_SCRIPTS_DIR)
#   et les binaires rtgen/rtsort/rcrack/rtdump dans /srv/cluster/mirage/bin
./deploy.sh
```

`deploy.sh` : `git pull --ff-only` puis `docker compose -f compose.prod.yml up -d --build`.

## Mise à jour (quotidien)

1. Sur le PC : commit + `git push` — la CI vérifie build et tests.
2. Sur le master : `ssh master 'cd /srv/cluster/mirage && ./deploy.sh'`.

**Rollback** : `ssh master 'cd /srv/cluster/mirage && git checkout <commit> && ./deploy.sh'`.

## Ce qui tourne sur le master

| Conteneur | Rôle | Persistance |
|---|---|---|
| mirage-server | API + ETL + pilotage (image multi-étage, non-root) | volume `mirage-workspace` |
| mirage-postgres | registre des campagnes, historique | volume `pg-data` |
| mirage-clickhouse | données scientifiques | volume `ch-data` |

Grafana n'est **pas** déployé : on utilise celui déjà hébergé sur le
master (port 3000), atteint par le même tunnel SSH.

## Sécurité

- `8085` (API) et `5432/8123/9000` ne sont exposés que sur **localhost du
  master** : aucun accès extérieur sans tunnel SSH.
- Le backend lit `/srv/cluster/results/**` en lecture seule ; ses sorties
  vont dans le volume `mirage-workspace`.
- `POSTGRES_PASSWORD` est requis (`.env`, jamais versionné).
- Image exécutée en utilisateur non-root (`mirage`, uid 10001).

## Suivi Slurm en direct

L'image embarque `slurm-client` ; le compose monte `/etc/slurm` et
`/var/run/munge` du master (adapter les chemins si besoin). Sans eux, le
suivi fonctionne quand même via les fichiers `slurm-*.out/.err` et
`slurm-{etape}-id` des campagnes.

## Première validation sur le réel (checklist)

1. `curl -s localhost:8085/api/health` → PostgreSQL/ClickHouse UP.
2. `POST /api/campaigns/refresh` → les campagnes réelles apparaissent.
3. Charger une vraie campagne dans le desktop → arborescence, fichiers,
   qualité, analyse.
4. Onglet Slurm → états enrichis par squeue/sacct.
5. Pilotage : **1. GÉNÉRER** (profil rcng-extended, paramètres modestes) →
   récupérer le job id → suivre dans l'onglet Slurm → 2/3/4 quand terminé.
6. Grafana : le bouton ouvre le dashboard du master (tunnel 3000).
7. Profil **rainbow (Rust)** : qualifier le format réel et renseigner
   `MIRAGE_ORCHESTRATION_RAINBOW_GEN_SCRIPT` le moment venu.

## Poste Windows

Dans MIRAGE Desktop → « Tunnel SSH… » : cocher le tunnel, hôte =
`master…`, utilisateur, clé ; ports 8085/3000 inchangés. L'URL de l'API
devient automatiquement `http://localhost:8085` (le bout du tunnel).
