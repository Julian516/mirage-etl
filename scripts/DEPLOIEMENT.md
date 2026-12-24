# Déploiement et câblage — scripts MIRAGE normalisés

**Objet** : mettre à jour le cluster MIRAGE (Debian 13, Slurm, 7 workers × 4 threads)
pour l'exécuter avec le moteur durci `8068409` et les scripts normalisés
(gen → sort → crack → report). Ce document couvre la mise à jour du moteur,
le déploiement des binaires et des scripts, le câblage de la télémétrie, la
recette de qualification et le mode opératoire des campagnes.

**Références** : `SPEC-NORMALISATION.md` (contrat des scripts),
`~/RainbowCrack-NG-Extended/AUDIT.md` (4 passes d'audit),
`~/RainbowCrack-NG-Extended/doc/telemetry.md` (collecte Prometheus).

---

## 1. Vue d'ensemble du câblage

```
contrôleur (master)                        workers (compute ×7)
┌──────────────────────────┐               ┌───────────────────────────┐
│ scripts normalisés       │    srun       │ rtgen (4 threads, rank)   │
│ submit-{rainbow,rsort,   │ ────────────► │ rtsort (table du worker)  │
│         rcrack,report}   │   NFS partagé │ rcrack (sa table par nœud ×7) │
│ check-campaign.py        │ ◄──────────── │ --metrics-json /.prom     │
│ (optionnel) Alloy        │               └───────────────────────────┘
│  └─► VictoriaMetrics     │
└──────────────────────────┘        /srv/cluster/results/campaigns/ (NFS)
```

- Chaque étape produit ses statuts (`status-<étape>`, `execution-<étape>.json`)
  et ses métriques natives `--metrics-json` (schéma `rcng.run.v1`).
- L'étape `report` agrège et contrôle : statut global `VALIDATED` ou `INVALID`.
- Munge est le prérequis d'authentification Slurm inter-nœuds : rien à
  configurer dans les scripts, mais `srun` multi-nœuds doit fonctionner.

## 2. Prérequis

| Élément | Exigence | Vérification |
|---|---|---|
| Slurm | partition `compute`, 7 nœuds, 4 CPU/nœud | `sinfo -p compute` |
| Munge | authentification inter-nœuds | `srun -N 2 -n 2 hostname` |
| NFS | `/srv/cluster` partagé, verrous `flock` | voir §8 |
| Compilation | GCC, `-O3 -std=c++17`, OpenSSL 3, libargon2 ≥ 20190702 | `apt list libargon2-dev` |
| Python | python3 (scripts, contrôles, tests) | `python3 --version` |
| Utilisateur | `mirage` (propriétaire des binaires/scripts/campagnes) | `id mirage` |

## 3. Mise à jour du moteur

```bash
cd ~/RainbowCrack-NG-Extended-audit     # clone du dépôt sur hpc-master
git fetch origin
git switch audit/prod-hardening-20261210
git pull --ff-only
git log -1 --oneline          # attendu : 133fce4 (moteur 8068409)

cd src
make clean
make -j4 all
make check-runtime            # ./runtime-tests .
make check-telemetry          # tests/check_telemetry.py
make check-rtgen              # argon2bench + tests/check_rtgen.py
make check-argon2id           # argon2bench + tests/check_argon2id.py
```

Toutes les suites doivent passer **sans échec**. En cas de doute sur l'état
des objets : `make clean` d'abord (des `.o` périmés produisent des binaires
sans les durcissements — notamment le seal `rt-seal-v3`).

## 4. Déploiement des binaires

**Nommage — point critique** : les scripts et `metadata.json`
(`binaries_sha256`) appellent les binaires **sans suffixe** :
`$MIRAGE_BIN_DIR/rtgen`, `rtsort`, `rcrack`, `rtdump`. Installer les
exécutables du build durci sous un nom suffixé (`rtgen-audit`, …) laisserait
les jobs sur l'ancienne version. Deux options :
- installer le build durci **sous les noms nus** (recommandé, commandes
  ci-dessous), ou
- pour des essais sans toucher la prod : un répertoire séparé
  `bin-audit/` contenant les **noms nus** pointant vers les exécutables
  `-audit` (copies ou liens), et `MIRAGE_BIN_DIR=/srv/cluster/mirage/bin-audit`
  à l'export (§6).

```bash
cd ~/RainbowCrack-NG-Extended-audit/src
BIN=/srv/cluster/mirage/bin

# Vérifier qu'aucun job n'est en cours
squeue -u mirage

# Sauvegarde de la version précédente
sudo cp -a "$BIN" "${BIN}.backup-$(date +%Y%m%d-%H%M%S)"

# Installation — noms nus attendus par les scripts
sudo install -o mirage -g mirage -m 755 rtgen rtsort rcrack rtdump "$BIN/"
sudo install -o mirage -g mirage -m 755 argon2bench "$BIN/"   # optionnel (dimensionnement)
sudo install -o mirage -g mirage -m 644 charset.txt "$BIN/"

# Vérifications
sha256sum "$BIN"/{rtgen,rtsort,rcrack,rtdump,argon2bench}
ldd "$BIN/rtgen"     # libargon2 + libcrypto présents, pas de « not found »
ldd "$BIN/rcrack"
"$BIN/rtgen" --version     # « RainbowCrack-NG Extended rtgen (CLI 1, rt-16) »
"$BIN/rcrack" --help       # doit afficher --test-plains, --check-corpus, --results
# rtdump n'affiche pas de version exploitable (usage, exit 0) : comparer son
# empreinte installée à celle du build :
sha256sum "$BIN/rtdump" src/rtdump
```

## 5. Déploiement des scripts

Copier depuis le dépôt `mirage-etl` (ici : dossier `scripts/`) :

| Fichier | Mode | Rôle |
|---|---|---|
| `lib-mirage.sh` | 755 | bibliothèque commune |
| `submit-rainbow.sh`, `rainbow.sbatch` | 755/644 | étape génération |
| `submit-rsort.sh`, `rsort.sbatch` | 755/644 | étape tri |
| `submit-rcrack.sh`, `rcrack.sbatch` | 755/644 | étape cassage |
| `submit-report.sh` | 755 | étape rapport |
| `check-campaign.py` | 755 | contrôles + agrégats |
| `merge-crack.py` | 755 | fusion des résultats du crack (par worker → global) |
| `SPEC-NORMALISATION.md`, `DEPLOIEMENT.md` | 644 | documentation |

```bash
SCRIPTS=/srv/cluster/mirage/scripts
sudo cp -a "$SCRIPTS" "$SCRIPTS.backup-$(date +%Y%m%d-%H%M%S)"

sudo install -o mirage -g mirage -m 755 \
    lib-mirage.sh submit-rainbow.sh submit-rsort.sh \
    submit-rcrack.sh submit-report.sh check-campaign.py merge-crack.py "$SCRIPTS/"
sudo install -o mirage -g mirage -m 644 \
    rainbow.sbatch rsort.sbatch rcrack.sbatch \
    SPEC-NORMALISATION.md DEPLOIEMENT.md "$SCRIPTS/"

# Contrôles de syntaxe
for f in "$SCRIPTS"/lib-mirage.sh "$SCRIPTS"/submit-*.sh "$SCRIPTS"/*.sbatch; do
    bash -n "$f" || echo "SYNTAXE KO: $f"
done
python3 -m py_compile "$SCRIPTS/check-campaign.py" "$SCRIPTS/merge-crack.py"
```

> Les anciens fichiers `submit-rcrack.sh`/`rcrack.sbatch` (copies des scripts
> de génération) et `submit-rsort.sh`/`rsort.sbatch` (vides) sont **remplacés**
> par cette version. La sauvegarde ci-dessus conserve l'ancien état.
>
> **Essais sans toucher la prod** : déployer dans un répertoire séparé
> (`/srv/cluster/mirage/scripts-audit/` — même contenu, `MIRAGE_SCRIPTS`
> pointant dessus) et un `bin-audit/` (§4) ; les campagnes d'essai
> s'exécutent alors avec les nouveaux scripts et binaires sans modifier
> l'installation de production.

## 6. Configuration (`MIRAGE_*`)

Les valeurs par défaut sont dans `lib-mirage.sh` ; elles se surchargent par
l'environnement de l'utilisateur `mirage`. Pour des valeurs permanentes,
ajouter dans `~mirage/.bashrc` (ou un profil `/etc/profile.d/mirage.sh`) :

```bash
export MIRAGE_ROOT=/srv/cluster/results/campaigns
export MIRAGE_SCRIPTS=/srv/cluster/mirage/scripts
export MIRAGE_BIN_DIR=/srv/cluster/mirage/bin
export MIRAGE_GIT_REPO=/home/mirage/RainbowCrack-NG-Extended
export MIRAGE_TIME_LIMIT=00:30:00          # par défaut
export MIRAGE_MEMORY_LIMIT_MIB=5120        # ≤ 6 GiB Slurm, marge système
export MIRAGE_PROMETHEUS=0                 # 1 = instantané Prometheus par worker
```

**Budget mémoire (audit §5.1)** : `--memory-limit` doit couvrir
`threads × profil Argon2id + threads × 8 MiB (piles) + blocs de tri`.
Profil 4 MiB → 4 threads ≈ 100 MiB, confortable. Profil 256 MiB
(`argon2idm256t6p1`) → 4 threads ≈ 1,1 GiB minimum ; ajuster en conséquence.

## 7. Câblage télémétrie (optionnel, recommandé)

1. **JSON** : automatique, rien à faire. Un `metrics.json` par invocation
   (gen/sort par worker, crack par worker puis fusion `crack/metrics.json`)
   est agrégé par le rapport.
2. **Prometheus** : activer `MIRAGE_PROMETHEUS=1` à la soumission gen. Chaque
   worker publie `worker-*/metrics.prom` (instantané textfile, remplacé
   atomiquement, toutes les 5 s et à l'arrêt).
3. **Collecteur** (Alloy/VictoriaMetrics sur le contrôleur) :
   - intégrer le fragment `doc/rtgen.alloy` dans `/etc/alloy/config.alloy`
     (adapter le `remote_write` si un receiver existe déjà) ;
   - exposer au collecteur un lien `*.prom` par processus pointant vers le
     fichier final du worker (les fichiers restent dans `worker-*/`) ;
   - `sudo alloy validate /etc/alloy/config.alloy && sudo systemctl reload alloy` ;
   - après la première publication : `node_textfile_scrape_error{job="rtgen"} = 0`
     et `up{job="rtgen"} = 1` ;
   - validation des sept indicateurs :
     `python3 tests/check_victoriametrics.py --campaign <id> --job <id> --algorithm <h> --workers 7 --start <epoch>`.

## 8. Vérification du câblage (checklist)

```bash
# 1. Slurm + munge
sinfo -p compute -o '%n %c %m %T'
srun -N 2 -n 2 hostname          # deux nœuds répondent → munge OK

# 2. Binaires (rtdump n'a pas de --version exploitable : comparer l'empreinte)
for e in rtgen rtsort rcrack; do "$BIN/$e" --version; done
sha256sum "$BIN/rtdump" ~/RainbowCrack-NG-Extended-audit/src/rtdump

# 3. Scripts
bash -n "$SCRIPTS"/*.sh "$SCRIPTS"/*.sbatch
python3 -m py_compile "$SCRIPTS/check-campaign.py" "$SCRIPTS/merge-crack.py"

# 4. NFS : verrous et renommages atomiques (audit §5.4) — à faire depuis
#    DEUX nœuds distincts : le premier tient le verrou, le second doit
#    bloquer puis l'acquérir après libération.
cd /srv/cluster/results/campaigns
touch .nfs-probe
flock .nfs-probe -c 'echo lock-ok ; sleep 30' &   # nœud A : tient 30 s
flock .nfs-probe -c 'echo lock-ok'               # nœud B : doit attendre ~30 s
rm -f .nfs-probe

# 5. Mini-campagne de bout en bout (recette R1-R6 réduite)
submit-rainbow.sh sha256 loweralpha 2 2 0 10 50 4 2
# ... puis sort, crack, report (§9) ; attendre VALIDATED
```

## 9. Qualification pré-production (reste-à-faire de l'audit §5.4/§6.5)

Avant de confier les campagnes longues aux sept nœuds, valider sur le cluster
réel :

1. **Verrous NFS** : génération en cours sur A → nouvelle soumission sur B
   refusée (`.lock` + `flock`), pas de double écrivain.
2. **Reprise croisée** : `scancel -s INT` pendant la génération, reprise depuis
   un autre nœud → table, bitmaps et `results.csv` identiques au témoin
   ininterrompu (le déterminisme est déjà vérifié en local : sha256 identiques).
3. **Tri interrompu** : `scancel -s INT` pendant `rtsort` → resoumission
   (`--resume` systématique) → reprise par blocs `.rtsort-state/`.
4. **Crack interrompu** : `scancel -s INT` pendant rcrack → resoumission
   (checkpoints `crack/worker-*/results.csv.state` → `--resume` par worker)
   → aucune ligne perdue ni dupliquée, fusion identique au témoin.
5. **Durabilité** : coupure du stockage pendant l'écriture → reprise cohérente
   (publication data-first, checksum-last du moteur).

## 10. Mode opératoire d'une campagne

Soumission **manuelle par étape** — vérifier le statut avant de continuer.

```bash
# 1. Génération (ex. baseline argon2id : 4 MiB, t2, p1 — tables 7×7000, L100)
submit-rainbow.sh argon2idm4t2p1 loweralpha 5 5 0 100 7000 4 7
# NOTER le « Dossier : » affiché — c'est LA campagne. Ne pas le redécouvrir
# par ls | head (risque de sélectionner la campagne d'un collègue).
JOB=/srv/cluster/results/campaigns/job-15_argon2idm4t2p1_L100_M7000_<STAMP>
squeue -u mirage
cat "$JOB/status-gen"                     # attendre COMPLETED
cat "$JOB/execution-gen.json"

# 2. Tri (une table par worker)
submit-rsort.sh "$JOB" 4
cat "$JOB/status-sort"                    # attendre COMPLETED

# 3. Cassage réparti (corpus de référence, 4 threads par worker, une table
#    par nœud, fusion « found gagne »)
submit-rcrack.sh "$JOB" corpus.txt 4
cat "$JOB/status-crack"                   # attendre COMPLETED
head "$JOB/crack/results.csv"             # union des workers

# 4. Rapport (contrôles + agrégats + statut global)
submit-report.sh "$JOB"
cat "$JOB/status"                         # VALIDATED ou INVALID
cat "$JOB/report/check-report.json"       # détail des contrôles
```

**Monitoring** :

```bash
squeue -u mirage
sacct -X --format=JobID,JobName%45,State,Elapsed,AllocCPUS,ExitCode
```

**Arrêt / reprise** : `scancel -s INT <jobid>` (SIGINT — **jamais** SIGKILL).
Le statut passe à `INTERRUPTED` puis :

- **sort / crack / report** : resoumettre la même étape **avec le même
  `JOB`** (`submit-rsort.sh "$JOB"`, `submit-rcrack.sh "$JOB"`,
  `submit-report.sh "$JOB"`) — reprise automatique (`--resume` systématique
  pour rtsort ; checkpoints `crack/worker-*/results.csv.state` pour rcrack) ;
- **gen** : `submit-rainbow.sh` crée **toujours une nouvelle campagne**.
  Reprendre la génération interrompue soit par requeue du même job
  (`scancel --requeue <jobid>` — même dossier, `--resume` automatique car la
  table existe), soit en resoumettant `rainbow.sbatch` manuellement dans le
  dossier de la campagne avec les variables de l'étape (cf. §9.2 « reprise
  croisée »). **Ne pas relancer `submit-rainbow.sh` à l'identique** : cela
  démarre une seconde campagne.

**Nettoyage pour redémarrage à zéro d'un worker** : supprimer les fichiers de
`worker-<i>/` (table, bins, seals) puis reprendre la génération dans le même
dossier (les fichiers manquants sont régénérés, `--resume` sur les autres).

## 11. Dépannage

| Symptôme | Cause probable | Action |
|---|---|---|
| `status-<étape>` = `INTERRUPTED` | `scancel -s INT` | resoumettre la même étape (reprise auto) |
| `status-<étape>` = `FAILED` | erreur du binaire | lire `slurm-<étape>-<id>.err`, `rtgen.log`/`sort.log`/`crack/rcrack.log` |
| `checkpoint exists; use --resume` | checkpoint sans `--resume` | les scripts ajoutent `--resume` automatiquement (par worker pour le crack) ; si le corpus a changé, le moteur refuse : purger `crack/` |
| `results are in use` | deux rcrack sur le même `crack/worker-*/results.csv` | attendre la fin du premier |
| `charset X not found in charset.txt` | alphabet inconnu ou fichier non déployé | vérifier `$MIRAGE_BIN_DIR/charset.txt` |
| `Invalid chain range` | `COUNT×NODES > espace` | réduire COUNT/NODES (le soumetteur contrôle déjà) |
| seal `rt-seal-v2` observé **en génération** | binaires périmés | `make clean && make -j4 all` puis redéploiement (§3-§4) |
| `sort.log` vide | **normal** : le moteur actuel est silencieux | la validation passe par `sort-metrics.json` + seal |
| `rcrack -l` refusé sur `argon2idm256t6p1` | contrainte moteur : tables campagne en `--test-plains` uniquement | utiliser le mode corpus |
| mémoire insuffisante | `--memory-limit` < threads × profil + piles | augmenter `MIRAGE_MEMORY_LIMIT_MIB` ou réduire les threads |
| `check-campaign.py` INVALID sur job-151 | formats périmés (avant durcissement) | normal : le contrôleur cible les campagnes nouvelles |
| statut global `PARTIAL` | campagne gen+sort sans crack | attendu ; exécuter l'étape crack puis relancer le rapport |
| mélange de modes crack | artefacts corpus + run `-l` | purger `crack/` (le soumetteur refuse ce mélange) |

## 12. Différences avec l'ancien système

| Ancien | Nouveau |
|---|---|
| Alphabet/longueur codés en dur | paramétrables (`CHARSET MIN MAX INDEX`) |
| Télémétrie native non utilisée | `--metrics-json` systématique + Prometheus activable |
| Statut `COMPLETED` = « srun a réussi » | statuts par étape + `VALIDATED`/`INVALID` après contrôles |
| Versionnage : empreinte de rtgen seul | 4 binaires + commit git dans `metadata.json` |
| Tri / cassage non orchestrés | `submit-rsort.sh` / `submit-rcrack.sh` avec reprise |
| Pas de contrôle d'intégrité | seals v3 + `.params`, `rtsort --verify`, `rcrack --check-corpus`, `check-campaign.py` (40+ contrôles) |
| `trap EXIT` fragile | `finalize()` commune + SIGINT/SIGTERM → `INTERRUPTED` |
| `COUNT×NODES` vérifié sur 11 881 376 | espace calculé depuis `charset.txt` (tout alphabet) |
