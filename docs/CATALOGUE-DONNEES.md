# Catalogue des données MIRAGE — Lot 01

Qualification des données réellement produites par le cluster HPC MIRAGE,
réalisée sur les campagnes de test présentes dans `test-data/` :

| Campagne | Algorithme | Process | État |
|---|---|---|---|
| `job-4_sha256_L16_M20000000_20261213T125824Z` | sha256 | Génération → Tri → Crackage | VALIDATED |
| `job-5_argon2idm256t6p1_L100_M700_20261213T134535Z` | argon2idm256t6p1 | Génération → Tri → Crackage | VALIDATED |

Producteur : **Rainbowcrack-ng-extended** (branche `audit`), pipeline
`rtgen → rtsort → rcrack` orchestré par Slurm, avec télémétrie JSON + Prometheus.
Un second profil existe — **rainbow (Rust)** — dont le format reste à qualifier ;
l'application le prend en charge via une abstraction de profil (voir
`CampaignProfile`).

> **Invariant : les fichiers originaux ne sont jamais modifiés.** L'ETL ne fait
> que lire `/srv/cluster/results/**` ; ses sorties vont dans un espace de travail
> séparé (`etl-workspace/`).

---

## 1. Arborescence d'une campagne

```
job-4_sha256_L16_M20000000_20261213T125824Z/
├── metadata.json               # Configuration de la campagne (schéma ci-dessous)
├── execution-{gen,sort,crack,report}.json   # Exécution de chaque étape
├── status                      # Jeton d'état global (VALIDATED)
├── status-{gen,sort,crack,report}           # Jeton d'état par étape
├── slurm-{gen,sort,crack}-id              # Id du job Slurm (entier)
├── slurm-{gen,sort,crack}-{id}.out / .err # Sorties Slurm
├── charset.txt                 # Alphabet (définition rainbowcrack ou ligne "nom = [..]")
├── references.txt              # Corpus de cibles (1 texte clair par ligne)
├── temoins-{...}.txt           # Jeu témoin (sous-ensemble de contrôle du corpus)
├── worker-{0..N-1}/            # Une table par worker (règle start = rank × chains_per_worker)
│   ├── {algo}_{charset}#{min}-{max}_{index}_{len}x{chains}_{table}.start{start}.rt
│   │   ├── .rt                  # Table arc-en-ciel (binaire, ~320 Mo ici)
│   │   ├── .rt.params           # rcng-params-v1 : start, empreinte de l'alphabet
│   │   ├── .rt.integrity        # rt-seal-v2 : scellement de la table triée
│   │   ├── .rt.lock             # Verrou (vide)
│   │   ├── .rt.coverage.bin     # Bitmap couverture (1 bit / position, espace/8 octets)
│   │   ├── .rt.hashed-coverage.bin
│   │   └── .rt.argon2           # Profil argon2 uniquement : RCNG_ARGON2ID_V1
│   ├── rtgen.log                # Journal natif de génération
│   ├── metrics.json             # Télémétrie rcng.run.v1 (rtgen)
│   ├── metrics.prom             # Télémétrie Prometheus
│   ├── sort.log                 # Journal du tri (vide : moteur silencieux)
│   ├── sort-metrics.json        # Télémétrie rtsort
│   └── sort-metrics.prom
├── crack/                       # Étape de cassage
│   ├── rcrack.log               # Fusion des journaux ("===== worker-N =====")
│   ├── metrics.json             # Télémétrie agrégée + section "merge"
│   ├── results.csv              # Résultats consolidés (union « found gagne »)
│   └── worker-{0..N-1}/
│       ├── rcrack.log           # Statistiques natives (trouvés, marches, fausses alarmes…)
│       ├── metrics.json         # Télémétrie rcrack du worker
│       ├── metrics.prom
│       ├── results.csv          # row,status par worker
│       └── results.csv.state    # Checkpoint rt-corpus-v1
└── report/
    ├── campaign-report.json     # mirage.campaign-report.v1 (synthèse)
    └── check-report.json        # mirage.check.v1 (135 contrôles qualité)
```

## 2. Schémas JSON

### 2.1 `metadata.json` — configuration de campagne

| Champ | Type | Exemple (sha256) | Exemple (argon2) |
|---|---|---|---|
| `campaign_id` | string | `job-4_…` | `job-5_…` |
| `created_utc` | ISO-8601 | `2026-12-13T12:58:24.808817+00:00` | |
| `engine.git_commit` / `.git_branch` | string\|null | `null` | |
| `binaries_sha256.rtgen_sha256` … | string | empreintes des 4 binaires | |
| `algorithm` | string | `sha256` | `argon2idm256t6p1` |
| `charset` | string | `mirage-ab` | `loweralpha` |
| `plaintext_min` / `plaintext_max` | int | 28 / 28 | 5 / 5 |
| `index` | int | 0 | 0 |
| `space` | long | 268435456 (2²⁸) | 11881376 |
| `chain_length` | int | 16 | 100 |
| `chains_per_worker` | long | 20000000 | 700 |
| `total_chains` | long | 140000000 | 4900 |
| `threads_per_worker` | int | 4 | 4 |
| `workers` | int | 7 | 7 |
| `start_chain_rule` | string | `rank * chains_per_worker` | |
| `coverage` | bool | true | |
| `time_limit` | string | `2-00:00:00` | |
| `memory_limit_mib` | long | 5120 | |
| `telemetry.metrics_json` / `.prometheus` / `.interval_seconds` | | true / true / 5 | |
| `corpus.path` / `.sha256` / `.rows` | | `references.txt` / 64-hex / 100000 | / 16 |
| `crack_mode` | string | `distributed-per-table` | |

### 2.2 `execution-{étape}.json` — exécution d'une étape

```json
{"started_utc":"…Z","finished_utc":"…Z","elapsed_seconds":99.693901,
 "exit_code":0,"status":"COMPLETED"}
```
`status` observés : `COMPLETED`, `VALIDATED` (report), `RUNNING` (étape en cours).

### 2.3 `metrics.json` / `sort-metrics.json` — télémétrie `rcng.run.v1`

| Champ | Description |
|---|---|
| `schema` | `"rcng.run.v1"` |
| `tool` | `rtgen` \| `rtsort` \| `rcrack` |
| `status`, `exit_code` | succès / code |
| `wall_seconds`, `cpu_seconds` | temps |
| `peak_rss_bytes`, `memory_limit_bytes` | mémoire |
| `threads_requested` | threads |
| `parameters` | paramètres de l'outil (varie selon l'outil ; argon2 ajoute `argon2_m_kib`, `argon2_t`, `argon2_p`) |
| `counters` | compteurs (varie selon l'outil) |
| `measurements` | mesures dérivées (fractions de couverture, temps de lookup…) |
| `throughput` | `{unit, count, per_second}` |
| `merge` (rcrack agrégé) | `{workers, rule}` — règle `found-wins` |

Compteurs `rtgen` : `chains_completed`, `chains_started`, `chains_written`,
`hashes`, `positions_visited`, `reductions`, `revisits`, `unique_hashed`,
`unique_visited`, `generation_threads_used`.
Compteurs `rtsort` : `records_input`, `records_published`, `initial_runs`, …
Compteurs `rcrack` : `rows_processed`, `targets_found`, `targets_total`,
`false_alarms`, `lookup_hashes_total`, `table_validation_hashes`, …

### 2.4 `report/campaign-report.json` — `mirage.campaign-report.v1`

- `steps.{gen,sort,crack,report}` : `{status, exit_code, elapsed_seconds}`
- `aggregates` : `workers`, `chains_per_worker`, `total_chains`, `chain_length`,
  `space`, `targets_total`, `targets_found`, `targets_found_pct`,
  `false_alarms`, `crack_wall_seconds`, `crack_peak_rss_bytes`.

Exemple sha256 : 98028 / 100000 trouvés (98,028 %), 3 626 726 fausses alarmes.

### 2.5 `report/check-report.json` — `mirage.check.v1`

- `checks[]` : `{id, name, status, detail}`, `status` ∈ `ok|fail|skip`
- `summary` : `{total, ok, fail, skip}` (135 contrôles : 134 ok, 1 skip)
- `campaign_report` : copie du rapport de campagne (embarquée).

## 3. Formats texte et binaires

| Fichier | Format |
|---|---|
| `status*` | Jeton unique : `COMPLETED` \| `VALIDATED` \| `RUNNING` \| `FAILED` |
| `slurm-*-id` | Entier (id job Slurm) |
| `charset.txt` | Soit fichier rainbowcrack (`alpha = [A-Z]` …), soit ligne `nom = [..]` (ex. `mirage-ab = [AB]`) |
| `references.txt` | 1 texte clair par ligne (100000 lignes sha256, 16 lignes argon2) |
| `temoins-*.txt` | Jeu témoin : mêmes lignes (ordre du corpus) |
| `*.rt.params` | `rcng-params-v1` puis `start=N` puis `charset=<sha256 de l'alphabet>` |
| `*.rt.integrity` | `rt-seal-v2` + sha256 + `descriptor=` + `charset=<sha256>` + `-` + 2×64-hex (preuves) |
| `*.rt.argon2` | `RCNG_ARGON2ID_V1` puis `algorithm=`, `m_kib=`, `t=`, `p=`, `version=`, `salt=`, `digest_bytes=` |
| `*.rt` | Table arc-en-ciel binaire (16 octets/chaîne : 320 Mo pour 20 M de chaînes) |
| `*.rt.coverage.bin` | Bitmap, 1 bit par position de l'espace (espace/8 octets) |
| `results.csv` | En-tête `row,status` ; 1 ligne par ligne du corpus ; `status` ∈ `found` \| `missing` |
| `results.csv.state` | `rt-corpus-v1` + sha256 du corpus + `4 entiers` + 2×64-hex (preuves) |
| `metrics.prom` | Prometheus : labels `campaign_id, job_id, node, rank, algorithm, thread` |
| `rtgen.log` / `rcrack.log` / `sort.log` | Journaux natifs (stats : chaînes/s, couverture, fausses alarmes…) |
| `slurm-*.out` / `.err` | Sorties Slurm (traces FR : « worker-6 (hpc-worker7): génération terminée ») |

Nom de table encodé : `{algo}_{charset}#{min}-{max}_{index}_{len}x{chains}_{table}.start{start}.rt`.

## 4. Cohérence observée (base des contrôles qualité)

- `metadata.workers` == nombre de répertoires `worker-*` == nombre de tables `.rt`.
- Départ de table : `start == rank × chains_per_worker`.
- `worker-i/metrics.json (rtgen) chains_completed == chains_per_worker`.
- `crack/results.csv` == union « found gagne » des `crack/worker-*/results.csv` ;
  le nombre de lignes == `metadata.corpus.rows`.
- `campaign-report.aggregates.targets_found` == found de l'union ;
  `false_alarms` == somme des `false_alarms` des workers.
- Empreinte de l'alphabet : `metadata` ↔ `charset.txt` ↔ `*.rt.params` ↔ `*.rt.integrity`.
- Incohérence réelle détectée : `status-report` = `COMPLETED` alors que
  `execution-report.json` porte `VALIDATED` (le rapport est écrit avant la fin
  de sa propre étape) → contrôle qualité dédié, sévérité WARN.
- `check-report` embarqué : 135 contrôles dont 1 `skip`
  (« versionnage moteur : aucun commit git enregistré »).

## 5. Profils producteurs

| Profil | Détection | Spécificités |
|---|---|---|
| `rcng-extended` | `metadata.json` contenant `binaries_sha256` / `crack_mode` / `start_chain_rule` | artefacts décrits ci-dessus |
| `rainbow` (Rust) | à qualifier (marqueurs en attente des premières campagnes) | format inconnu pour l'instant — l'ETL l'isole sans le rejeter |
| `unknown` | sinon | campagne non reconnue (anciennes données de test par ex.) |

### 5.1 Variante antérieure du format rcng (campagne `job-151`)

`test-data/results/job-151` (argon2idm4t2p1, déc. 2026) utilise le schéma
antérieur :

- `plaintext_length` unique au lieu de `plaintext_min` / `plaintext_max`,
  pas de champ `index` ;
- empreinte `rtgen_sha256` à plat (pas de bloc `binaries_sha256`) ;
- pas de télémétrie `metrics.json` ni de `*.rt.params` / `*.rt.integrity` /
  `*.rt.argon2` ;
- les tables triées sont copiées dans `sorted-{date}/` ;
- son `check-report.json` embarqué signale lui-même l'écart :
  « manquants: plaintext_min, plaintext_max, index » (1 fail / 1 contrôle).

La chaîne de lecture l'accepte (profil `rcng-extended`, contrôles dégradés en
`SKIP` quand l'artefact n'existe pas, propagation du `FAIL` embarqué).

## 6. Implémentation

Le catalogue est matérialisé dans `mirage-common` :

- `profile/` — détection de profil ;
- `model/` — records Jackson pour chaque schéma (`CampaignMetadata`,
  `RunMetrics`, `ExecutionRecord`, `CampaignReport`, `CheckReport`,
  `RtTableFile`, `TableParams`, `TableSeal`, `Argon2TableConfig`,
  `CrackResult`, `CrackCheckpoint`, agrégat `CampaignScan`) ;
- `io/` — lecteurs (`CampaignMetadataReader`, `MetricsReader`, `ResultsCsvReader`…) ;
- `quality/` — vérifications d'intégrité et de cohérence ;
- `etl/` — fusion des CSV (`found-wins`) et localisation des campagnes.

Les consommateurs :

- `mirage-server` — moteur ETL Apache Camel + ingestion ClickHouse/PostgreSQL
  + API REST (voir `Docker.md`) ;
- `mirage-desktop` — application Swing (`docs/APPLICATION-DESKTOP.md`).
