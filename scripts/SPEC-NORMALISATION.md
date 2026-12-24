# Spécification de normalisation — scripts MIRAGE (Slurm)

**Objet** : normaliser l'orchestration Slurm des trois outils du moteur
RainbowCrack-NG Extended (`rtgen`, `rtsort`, `rcrack`) sur le cluster
(7 workers × 4 threads), brancher la télémétrie native déjà implémentée
dans le code et gérer l'ensemble du processus d'une campagne :
génération → tri → cassage → compilation et validation des résultats.

## 1. Sources de vérité

| Élément | Référence |
|---|---|
| Code source | `~/RainbowCrack-NG-Extended`, branche `audit/prod-hardening-20261210`, moteur `8068409` (4ᵉ passe d'audit, 2026-12-10) |
| CLI exacte | `src/RunMetrics.cpp` (`runTool`) + `main()` de `RainbowTableGenerate.cpp`, `RainbowTableSort.cpp`, `RainbowCrack.cpp` |
| Télémétrie | `src/Telemetry.{h,cpp}`, `doc/telemetry.md`, `doc/rtgen.alloy`, `tests/check_victoriametrics.py` |
| Audit | `AUDIT.md` (4 passes, verdicts, recommandations cluster §5) |

Toute option utilisée par les scripts doit exister dans `runTool` ou dans
les `usage` des trois outils. **Aucune option ne doit être inventée.**

### 1.1 Interfaces CLI (extraits du code, version vérifiée)

```
rtgen   HASH CHARSET MIN MAX INDEX LENGTH COUNT SUFFIX
        [--coverage] [--start-chain N]
        [--metrics-file PATH] [--metrics-interval N] [--metrics-per-thread]
        [--resume]
rtgen   HASH CHARSET MIN MAX INDEX -bench [repetitions]

rtsort  TABLE [--verify | --resume]

rcrack  TABLE... (-h HASH | -l FILE | -f FILE | --test-plains FILE)
rcrack  --check-corpus FILE
        Corpus : --results PATH --batch-size N --resume
        --test-plains : --threads N (hachage des références + lookup, défaut 1)
        -h / -l / -f / --check-corpus : mono-thread

Commun  : --threads N --memory-limit MiB --metrics-json PATH
          --quiet --verbose --help --version
Argon2id: --argon2-m KiB --argon2-t passes --argon2-p lanes
          (interdit avec rtsort ; réservé aux vérifications de profil rcrack)
```

Contraintes moteur (audit §4-§5) :

- **Pas de mode distribué dans le moteur** : rcrack lit les tables depuis le
  partage NFS. Le cassage réparti de MIRAGE est de l'**orchestration Slurm**
  (une tâche rcrack par table, §8) — le moteur n'est pas modifié.
- `-h`/`-l`/`-f` sont mono-thread ; le parallélisme de cassage passe par
  `--test-plains` (corpus de référence).
- Les tables `argon2idm256t6p1` (profil campagne) ne se cassent **que** par
  `--test-plains` ; `argon2idm4t2p1` (baseline) accepte aussi `-l`.
- Arrêt par SIGINT/SIGTERM (exit 128+sig, reprise exacte). **Jamais SIGKILL**.
- Sel Argon2id fixe `MIRAGE-TEST-0001`, seed de génération `20261118`.
- `--resume` est requis avec `--results` (rcrack) ; s'il existe un
  checkpoint (`.state`) sans `--resume`, rcrack refuse de démarrer.
- rtsort : lancer **systématiquement avec `--resume`** (checkpoints par bloc,
  audit §5.3) ; `--verify` valide sans modifier la table.

### 1.2 Routines de hachage et alphabets disponibles

- Routines : `lm ntlm md2 md4 md5 sha1 ripemd160 audible sha256`
  `argon2idm4t2p1` (4 MiB, t=2, p=1) `argon2idm256t6p1` (256 MiB, t=6, p=1)
- Alphabets : noms définis dans `charset.txt` (`alpha`, `alpha-numeric`,
  `alpha-numeric-symbol14`, `all`, `numeric`, `loweralpha`,
  `loweralpha-numeric`) + `byte` (256 caractères, intégré).

## 2. Vocabulaire des statuts

| Statut | Portée | Sens |
|---|---|---|
| `PREPARED` | étape | Dossier alloué, soumission faite ou en cours |
| `RUNNING` | étape | srun / binaire en cours |
| `COMPLETED` | étape | L'exécution a réussi (exit 0) |
| `FAILED` | étape | Exit non nul sans signal |
| `INTERRUPTED` | étape | Exit 128+signal (SIGINT/SIGTERM) — reprise attendue |
| `VALIDATED` | global | Rapport : tous les contrôles de cohérence passent (crack exécuté) |
| `PARTIAL` | global | Rapport : contrôles OK sur les étapes présentes, mais campagne incomplète (crack non exécuté) |
| `INVALID` | global | Rapport : au moins un contrôle échoue |

`COMPLETED` signifie uniquement que l'exécution s'est bien terminée.
La **validation scientifique** est le fait exclusif du rapport (`VALIDATED`).

Étapes : `gen`, `sort`, `crack`, `report`.

## 3. Variables d'environnement (`MIRAGE_*`)

| Variable | Défaut | Usage |
|---|---|---|
| `MIRAGE_ROOT` | `/srv/cluster/results/campaigns` | Racine des campagnes |
| `MIRAGE_SCRIPTS` | `/srv/cluster/mirage/scripts` | Dossier des scripts |
| `MIRAGE_BIN_DIR` | `/srv/cluster/mirage/bin` | Dossier des binaires |
| `MIRAGE_GIT_REPO` | `/home/mirage/RainbowCrack-NG-Extended` | Dépôt pour le commit |
| `MIRAGE_PARTITION` | `compute` | Partition Slurm |
| `MIRAGE_SLURM_MEM` | `6G` | Mémoire Slurm par nœud |
| `MIRAGE_MEMORY_LIMIT_MIB` | `5120` | `--memory-limit` du moteur (MiB) |
| `MIRAGE_TIME_LIMIT` | `00:30:00` | Limite Slurm |
| `MIRAGE_MAX_WORKERS` | `7` | Nœuds maximum |
| `MIRAGE_MAX_THREADS` | `4` | Threads maximum par worker |
| `MIRAGE_PROMETHEUS` | `0` | 1 = instantané Prometheus (rtgen) |
| `MIRAGE_METRICS_INTERVAL` | `5` | Intervalle Prometheus (s) |
| `MIRAGE_BATCH_SIZE` | `512` | Taille de lot corpus (rcrack) |
| `MIRAGE_SORT_VERIFY` | `0` | 1 = rtsort --verify seul |
| `MIRAGE_HASHFILE` | vide | rcrack en mode `-l` (mono-thread) |
| `MIRAGE_REPORT_FORCE` | `0` | Rapport même si crack non COMPLETED |

## 4. Structure d'une campagne normalisée

```
job-N_<HASH>_L<CHAIN_LEN>_M<COUNT>_<STAMP>/
├── metadata.json            # identité de la campagne (voir §5)
├── charset.txt              # copie depuis $MIRAGE_BIN_DIR (racine = rcrack)
├── references.txt           # corpus synthétique (entrée du crack)
├── status                   # statut global
├── status-gen  status-sort  status-crack  status-report
├── execution-gen.json  execution-sort.json
├── execution-crack.json  execution-report.json
├── slurm-gen-id  slurm-sort-id  slurm-crack-id
├── slurm-gen-<ID>.out/err  slurm-sort-<ID>.out/err  slurm-crack-<ID>.out/err
├── worker-0/ ... worker-6/
│   ├── charset.txt
│   ├── rtgen.log            # sortie complète de rtgen
│   ├── metrics.json         # --metrics-json (rcng.run.v1)
│   ├── metrics.prom         # si MIRAGE_PROMETHEUS=1
│   ├── <table>.start<N>.rt
│   ├── <table>.start<N>.rt.coverage.bin
│   ├── <table>.start<N>.rt.hashed-coverage.bin
│   ├── <table>.start<N>.rt.params      (rcng-params-v1)
│   ├── <table>.start<N>.rt.integrity   (rt-seal-v3, réécrit v2 par rtsort)
│   ├── <table>.start<N>.rt.argon2      (sidecar profil, si argon2id)
│   ├── <table>.start<N>.rt.lock        (verrou flock, laissé en place)
│   ├── sort.log  sort-metrics.json    # tri (journal vide avec le moteur actuel)
│   └── sort-verify.log  sort-verify-metrics.json  # si --verify
│   (répertoire transitoire .rtsort-state/ supprimé en fin de tri)
├── crack/
│   ├── worker-0/ ... worker-6/  # une tâche rcrack par worker (SA table)
│   │   ├── rcrack.log
│   │   ├── metrics.json
│   │   ├── results.csv          # corpus : lignes de ce worker (row,status)
│   │   └── results.csv.state    # checkpoint rt-corpus-v1 (corpus)
│   ├── rcrack.log               # fusion : concaténation des journaux
│   ├── metrics.json             # fusion : agrégation rcng.run.v1
│   ├── results.csv              # corpus : union « found gagne »
│   └── results.txt              # -l : plaintexts trouvés extraits
└── report/
    ├── check-report.json    # contrôles détaillés (mirage.check.v1)
    └── campaign-report.json # agrégats de campagne
```

Nom de table : `<HASH>_<CHARSET>#<MIN>-<MAX>_<INDEX>_<LEN>x<COUNT>_<SUFFIX>.rt`,
avec `.start<N>` inséré avant `.rt` quand `--start-chain N` est utilisé
(construction exacte du moteur). Les scripts utilisent `SUFFIX=0` et
`--start-chain = rank * COUNT`.

## 5. Contrat `metadata.json` (écrit par l'étape gen, enrichi ensuite)

```json
{
  "campaign_id": "job-N_sha256_L100_M7000_20261210T000000Z",
  "created_utc": "2026-12-10T00:00:00+00:00",
  "engine": {"git_commit": "8068409", "git_branch": "audit/prod-hardening-20261210"},
  "binaries_sha256": {"rtgen": "...", "rtsort": "...", "rcrack": "...", "rtdump": "..."},
  "algorithm": "sha256",
  "charset": "loweralpha",
  "plaintext_min": 5, "plaintext_max": 5, "index": 0,
  "space": 11881376,
  "chain_length": 100,
  "chains_per_worker": 7000,
  "total_chains": 49000,
  "threads_per_worker": 4,
  "workers": 7,
  "start_chain_rule": "rank * chains_per_worker",
  "coverage": true,
  "crack_mode": "distributed-per-table",
  "time_limit": "00:30:00",
  "memory_limit_mib": 5120,
  "telemetry": {"metrics_json": true, "prometheus": false, "interval_seconds": 5},
  "corpus": {"path": "references.txt", "sha256": "...", "rows": 100}
}
```

- `binaries_sha256` : empreinte des **quatre** binaires (rtgen, rtsort,
  rcrack, rtdump).
- `crack_mode` : `distributed-per-table` — cassage réparti par table (§8),
  renseigné par `submit-rcrack.sh`.
- `engine.git_commit` : `git rev-parse HEAD` du dépôt, `null` si indisponible
  (non bloquant).
- `corpus` : renseigné par `submit-rcrack.sh` au moment du cassage.

## 6. Étape 1 — Génération

**Soumission** : `submit-rainbow.sh HASH CHARSET MINLEN MAXLEN INDEX
CHAIN_LENGTH CHAINS_PER_WORKER [THREADS] [NODES]` (défauts : 4 threads, 7 nœuds).

Contrôles du soumetteur :

- `HASH`/`CHARSET` : identifiants `[A-Za-z0-9_-]+` ;
- `MINLEN`..`NODES` : entiers positifs ; `MINLEN <= MAXLEN` ;
  `THREADS <= 4`, `NODES <= 7` ;
- `CHAINS_PER_WORKER * NODES <= space` où
  `space = Σ |CHARSET|^l` pour `l ∈ [MINLEN..MAXLEN]`, taille de l'alphabet
  lue dans `$MIRAGE_BIN_DIR/charset.txt` (`byte` → 256) ;
- allocation du numéro de campagne sous verrou (`flock`), création
  `job-N_.../` et des `worker-0..NODES-1/` ;
- `charset.txt` copié à la racine de la campagne ;
- `metadata.json` (§5), `status=PREPARED`, soumission, `slurm-gen-id`.

**`rainbow.sbatch`** (par worker, `srun --kill-on-bad-exit=1`) :

```
cd worker-$RANK ; cp $MIRAGE_BIN_DIR/charset.txt .
TABLE=<nom>.start$((RANK*COUNT)).rt
rtgen HASH CHARSET MIN MAX INDEX LENGTH COUNT 0 \
    --start-chain $((RANK*COUNT)) --coverage \
    --threads $THREADS --memory-limit $MEM_MIB \
    --metrics-json metrics.json \
    [--metrics-file metrics.prom --metrics-interval N --metrics-per-thread] \
    [--resume]                       # si TABLE existe déjà
```

- `--resume` ajouté automatiquement si la table existe (reprise exacte ;
  le manifeste `.params` contrôle `start` et l'empreinte de l'alphabet).
  La reprise d'une génération interrompue se fait **dans le même dossier**
  (requeue du job ou resoumission manuelle de `rainbow.sbatch`) :
  `submit-rainbow.sh` crée toujours une nouvelle campagne.
- Redémarrage à zéro : l'opérateur supprime les fichiers du worker avant de
  resoumettre (même dossier).
- Statuts : `RUNNING` puis `COMPLETED`/`FAILED`/`INTERRUPTED` via
  `finalize()` (trap EXIT + INT/TERM → exit 130/143).

## 7. Étape 2 — Tri

**Soumission** : `submit-rsort.sh CAMPAIGN_DIR [THREADS]` (défaut : valeur de
`metadata.json`). Précondition : `status-gen == COMPLETED`. Vérifie pour
chaque worker la présence de la table scellée (`.integrity`).

**`rsort.sbatch`** (une tâche par worker, `srun --kill-on-bad-exit=1`) :

```
cd worker-$RANK
rtsort TABLE --resume --threads $THREADS --memory-limit $MEM_MIB \
    --metrics-json sort-metrics.json > sort.log 2>&1
```

- `--resume` systématique (checkpoints `.rtsort-state/`, reprise après
  interruption) ;
- `MIRAGE_SORT_VERIFY=1` : `rtsort TABLE --verify` (validation seule, sans
  modification) — utilisé pour contrôler un tri déjà fait ;
- le tri est publié par renommage atomique ; `rtsort` réécrit `.integrity`
  en format **`rt-seal-v2`** (empreinte de la table triée + sha256 du
  fichier charset.txt) : après le tri, les champs v3 (`start`, empreinte de
  l'alphabet chargé) ne subsistent que dans `.params` (`rcng-params-v1`) —
  comportement du moteur `8068409`, pris en compte par `check-campaign.py`.

## 8. Étape 3 — Cassage (réparti par table)

**Soumission** : `submit-rcrack.sh CAMPAIGN_DIR [CORPUS_FILE] [THREADS]`.

Principe : **aucune donnée cassée n'est dupliquée** — chaque nœud cracke
**sa propre table** (le worker i cracke la table du worker i) avec le
**corpus complet**, puis les résultats des workers sont **fusionnés**
(« found » gagne). Le moteur n'a pas de mode distribué : la répartition est
de l'orchestration (une invocation rcrack indépendante par worker, lecture
des tables sur le partage NFS).

- `CORPUS_FILE` copié vers `references.txt` (si fourni), sinon le fichier
  existant est utilisé ; `metadata.json["corpus"]` mis à jour (chemin,
  sha256, nombre de lignes) ; `metadata.json["crack_mode"]` =
  `distributed-per-table` ;
- précondition : `status-sort == COMPLETED` ;
- mode corpus (défaut) : `--test-plains` (parallèle, 4 threads par worker) ;
- `MIRAGE_HASHFILE=...` : mode `-l` (mono-thread, threads forcés à 1).

**`rcrack.sbatch`** (une tâche par worker, `srun --kill-on-bad-exit=1`,
puis fusion sur le nœud maître) :

```
srun … (une tâche par nœud, RANK = SLURM_PROCID)
  cd $JOB   # charset.txt à la racine
  TABLE=worker-$RANK/<nom>.start$((RANK*COUNT)).rt
  rcrack $TABLE \
      --test-plains references.txt \
      --results crack/worker-$RANK/results.csv --batch-size 512 \
      --threads $THREADS \
      --memory-limit $MEM_MIB \
      --metrics-json crack/worker-$RANK/metrics.json \
      [--resume]           # si crack/worker-$RANK/results.csv.state existe
  # mode -l : rcrack $TABLE -l $MIRAGE_HASHFILE --memory-limit $MEM_MIB \
  #   --metrics-json crack/worker-$RANK/metrics.json   (threads = 1)
python3 merge-crack.py $JOB    # fusion, après la fin du srun
```

- chaque worker cracke le corpus complet contre sa seule table : une
  référence est trouvée par le worker dont la table contient la chaîne. La
  marche de candidats est rejouée sur chaque nœud — le coût CPU total est
  ≈ constant (seul le hachage du corpus est dupliqué, négligeable sauf
  Argon2id) — mais le temps de mur est divisé par le nombre de workers et
  la mémoire par nœud aussi (une table au lieu de sept) ;
- `--resume` **par worker** : le checkpoint `crack/worker-N/results.csv.state`
  (`rt-corpus-v1`) est ajouté automatiquement s'il existe (sinon rcrack
  refuserait de démarrer). Une reprise redémarre le srun complet (une
  tâche par worker) puis la fusion ;
- **fusion** (`merge-crack.py`, exécutée par l'sbatch après le srun) :
  - `crack/results.csv` : union des lignes 1..N — statut `found` si au
    moins un worker l'a trouvée, `missing` sinon ;
  - `crack/metrics.json` : agrégation `rcng.run.v1` (somme des compteurs,
    `targets_found` = union, `targets_total`/`rows_processed` = lignes,
    `tables_requested` = workers, `wall_seconds` = max) ;
  - `crack/rcrack.log` : concaténation des journaux des workers ;
  - mode `-l` : `crack/results.txt` (plaintexts trouvés extraits des
    journaux).
  La fusion échoue (étape `FAILED`) si les workers ne couvrent pas les
  mêmes lignes 1..N — aucun résultat partiel n'est publié ;
- **un seul mode par campagne** : le mode `-l` refuse de démarrer si des
  artefacts de run corpus existent dans `crack/worker-*/` (et inversement
  le moteur refuse un corpus changé) ; pour changer de mode, purger
  `crack/` ;
- **validation** : `check-campaign.py` contrôle chaque worker (journal,
  `results.csv`, checkpoint, `metrics.json`) puis la fusion (union
  « found gagne », agrégation des compteurs) ; `rcrack --check-corpus`
  (§9) revalide nativement le corpus contre l'ensemble des tables ;
- produits : `crack/worker-*/…` (par worker) et `crack/results.csv`,
  `crack/metrics.json`, `crack/rcrack.log` (fusion).

## 9. Étape 4 — Rapport (compilation + validation)

**Soumission** : `submit-report.sh CAMPAIGN_DIR` (exécution directe, sans
Slurm — lecture de fichiers et vérifications courtes).
Précondition : `status-crack == COMPLETED` (sauf `MIRAGE_REPORT_FORCE=1`).

Déroulement :

1. `python3 check-campaign.py CAMPAIGN_DIR [--native]` :
   - contrôles de structure (fichiers, statuts, `execution-*.json`) ;
   - arithmétique de génération par worker (chaînes, positions, revisits,
     couverture vs `space`) croisée entre `rtgen.log`, `metrics.json`,
     `.params` et `.integrity` ;
   - tri (présence des logs/métriques, seal réécrit) ;
   - crack : par worker (`rcrack.log`, `results.csv`, `.state`,
     `metrics.json`) puis fusion (`crack/results.csv` = union « found
     gagne », `crack/metrics.json` = agrégation, compteurs croisés exacts) ;
   - `--native` : `rtsort TABLE --verify` sur chaque table et
     `rcrack --check-corpus references.txt` (validation par le moteur,
     binaires de `$MIRAGE_BIN_DIR`) ;
   - écrit `report/check-report.json` (schéma `mirage.check.v1`) et
     `report/campaign-report.json` (agrégats) ;
2. statut global `VALIDATED` si tous les contrôles passent et que l'étape
   crack est `COMPLETED`, `PARTIAL` si le crack n'a pas été exécuté,
   `INVALID` sinon (l'exécution peut être `COMPLETED` et la campagne
   `INVALID`) ;
3. `execution-report.json` + résumé sur la sortie standard.

## 10. Télémétrie

- **`--metrics-json`** : systématique, un fichier par invocation
  (gen par worker, sort par worker, crack par worker — fusionnés par
  `merge-crack.py` en `crack/metrics.json`). Schéma `rcng.run.v1` :
  statut, `wall_seconds`, `cpu_seconds`, `peak_rss_bytes`,
  `memory_limit_bytes`, `threads_requested`, `parameters`, `counters`,
  `measurements`, `throughput`. Le rapport agrège ces fichiers.
- **Prometheus (rtgen)** : activé par `MIRAGE_PROMETHEUS=1`.
  `--metrics-file metrics.prom --metrics-interval N --metrics-per-thread`
  publie un instantané textfile par worker (`mirage_*_total`, labels
  campagne/job/algorithme/processus/nœud/thread). Raccordement collecteur :
  `doc/telemetry.md` + fragment `doc/rtgen.alloy` (Alloy/VictoriaMetrics),
  vérification par `tests/check_victoriametrics.py`.

## 11. Règles opérationnelles

1. **Soumission manuelle par étape** : l'opérateur vérifie
   `status-<étape>` et `execution-<étape>.json` avant l'étape suivante.
2. **Arrêt** : `scancel -s INT <jobid>` (SIGINT) ou `-s TERM` ; jamais
   SIGKILL (le trap EXIT ne s'exécute pas sur SIGKILL, les snapshots finaux
   et la reprise sont perdus). Un `INTERRUPTED` se reprend par
   resoumission de la même étape (`--resume` automatique ; crack : reprise
   par worker puis fusion complète). Sort/crack/report se resoumettent sur
   le même `CAMPAIGN_DIR` ; gen se reprend par requeue ou resoumission
   manuelle dans le même dossier (le soumetteur crée une nouvelle
   campagne).
3. **Validation** : seule l'étape report peut produire `VALIDATED`.
   Un `COMPLETED` sur gen/sort/crack ne certifie pas le résultat.
4. **Reproductibilité** : toute campagne porte le commit moteur et les
   empreintes des quatre binaires ; le seed fixe et `--start-chain`
   rendent les plages déterministes et rejouables.
5. **Qualification NFS/Slurm** (reste-à-faire de l'audit §5.4/§6.5) : avant
   les campagnes longues, valider sur le cluster réel la reprise croisée
   entre nœuds, les verrous et la durabilité des renommages atomiques.

## 12. Matrice de recette

| N° | Scénario | Critère |
|---|---|---|
| R1 | gen 7×4 sha256 `loweralpha` 5-5, 100 chaînes/worker | 7 tables scellées (`.params`+`.integrity`), `metrics.json` par worker, status-gen COMPLETED |
| R2 | R1 interrompu (SIGINT) puis resoumis | reprise exacte : `chains_resumed` = préfixe, table identique au témoin ininterrompu |
| R3 | sort sur R1 | tables triées, seals réécrits, `sort-metrics.json` success |
| R4 | crack corpus 100 références sur R3, réparti (7 workers × 4 threads, une table chacun) | `results.csv` fusionné 100 lignes (union), compteurs `metrics.json` agrégés cohérents, status-crack COMPLETED |
| R5 | R4 interrompu puis resoumis | reprise par worker (checkpoint par table) : aucune ligne perdue ni dupliquée, fusion identique au témoin ininterrompu |
| R6 | report sur R4 | `check-campaign.py` exit 0, status global VALIDATED |
| R7 | report avec incohérence injectée | exit ≠ 0, status INVALID, contrôle fautif identifié |
| R8 | gen argon2idm4t2p1 7×4 (chaînes courtes) | idem R1 avec sidecar `.argon2` |
| R9 | `rtsort --verify` après tri (MIRAGE_SORT_VERIFY=1) | exit 0 sur les 7 tables |
| R10 | `rcrack --check-corpus` sur le corpus | exit 0 |
| R11 | fusion incohérente injectée (`results.csv` d'un worker tronqué) | check-campaign exit ≠ 0, contrôle de fusion fautif identifié |
