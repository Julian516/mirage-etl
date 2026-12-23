# Intégration Slurm — lot 08

Suivi et **pilotage** des traitements expérimentaux MIRAGE via Slurm, depuis
le backend (qui s'exécute sur le master du cluster) et l'application desktop.

## Suivi (lecture)

Deux sources, combinées par `SlurmService` :

1. **Artefacts enregistrés dans chaque campagne** (toujours disponibles) :
   - `slurm-{gen,sort,crack,report}-id` — identifiant du job de l'étape ;
   - `slurm-{etape}-{id}.out` / `.err` — sorties des jobs.
   Une étape peut porter plusieurs tentatives (job-4 : deux tris, 198 puis
   199) ; toutes sont restituées, le job déclaré par `slurm-{etape}-id`
   étant marqué « primary ».
2. **État en direct** (si le cluster est joignable) :
   - `squeue -h -j <ids> -o "%i|%T"` — jobs encore en file ;
   - `sacct -n -P -o JobID,State,Elapsed,ExitCode -j <ids>` — comptabilité
     (état, durée, code de sortie).

Sans Slurm (poste de développement), le service se replie proprement sur
les artefacts et le message l'indique (« Slurm indisponible… »).

## Pilotage (soumission des étapes)

Le pilotage reprend l'interface réelle des scripts du cluster
(`scripts/`) :

| Étape | Script du cluster | Interface |
|---|---|---|
| 1. Génération | `submit-rainbow.sh` | `HASH CHARSET MIN MAX INDEX CHAIN_LENGTH CHAINS [THREADS] [NODES]` — crée la campagne (dossier, metadata.json, charset, statuts) puis soumet `sbatch` |
| 2. Tri | `submit-rsort.sh` | `CAMPAGNE [THREADS]` — exige `status-gen` COMPLETED |
| 3. Crackage | `submit-rcrack.sh` | `CAMPAGNE [CORPUS] [THREADS]` — exige `status-sort` COMPLETED |
| 4. Rapport | `submit-report.sh` | `CAMPAGNE` — exécution directe : check-campaign.py + merge-crack.py, statut global VALIDATED / PARTIAL / INVALID |

### Profils d'outils (rcng-extended / rainbow)

Le pilotage respecte la logique de profil des deux producteurs :

| Profil | Génération | Tri / crackage / rapport |
|---|---|---|
| `rcng-extended` | `submit-rainbow.sh` (rtgen) | `submit-rsort.sh` / `submit-rcrack.sh` / `submit-report.sh` |
| `rainbow` (Rust) | script à qualifier (`mirage.orchestration.rainbow-gen-script`) | à qualifier — le backend refuse explicitement tant que la chaîne n'est pas définie |

En simulation, une campagne `rainbow` est créée avec un marqueur `tool` :
elle est détectée `RAINBOW_RUST` par la chaîne de lecture (même logique que
les campagnes réelles), tandis qu'une campagne `rcng-extended` porte le
schéma metadata complet et est détectée `RCNG_EXTENDED`.

### Mode slurm (cluster)

`mirage.orchestration.mode=slurm` : le backend exécute ces scripts avec
l'environnement MIRAGE_* (root, scripts, binaires, mémoire, temps,
partition…) et récupère « Campagne : … / Slurm ID : … » de la sortie.
Configuration :

| Propriété | Défaut | Rôle |
|---|---|---|
| `mirage.orchestration.mode` | `simulation` | `slurm` sur le cluster |
| `mirage.orchestration.campaigns-root` | `{racine}/campaigns` | répertoire des campagnes (MIRAGE_ROOT) |
| `mirage.orchestration.scripts-dir` | (vide) | répertoire des scripts (obligatoire en slurm) |
| `mirage.orchestration.bin-dir` | (vide) | répertoire des binaires rtgen/rtsort/rcrack/rtdump |
| `mirage.orchestration.memory-limit-mib` | 5120 | budget mémoire du moteur |
| `mirage.orchestration.time-limit` | 00:30:00 | limite Slurm |
| `mirage.orchestration.partition` / `slurm-mem` | compute / 6G | ressources Slurm |
| `mirage.orchestration.max-workers` / `max-threads` | 7 / 4 | garde-fous |
| `mirage.orchestration.timeout-seconds` | 60 | délai des commandes |

### Mode simulation (développement)

Sans Slurm, les soumissions produisent les mêmes sorties que les scripts
(campagne `job-{n}_{hash}_L{len}_M{count}_{date}`, metadata.json complet,
charset.txt standard, statuts PREPARED, `slurm-{etape}-id`) avec des
identifiants de jobs fictifs (90000+n, 90100+n, 90200+n). Les vérifications
de statut entre étapes (propres au cluster) ne sont pas appliquées et le
rapport indique qu'il s'exécute uniquement sur le cluster. La chaîne
complète est ainsi testable en développement ; les campagnes créées sont
découvertes et exploitables comme les autres.

## API

```
GET  /api/campaigns/{id}/slurm                 jobs + états (+ message)
POST /api/campaigns/{id}/slurm/submit/{step}   soumission générique (désactivée par défaut)
GET  /api/orchestration/status                 mode + répertoire des campagnes
POST /api/orchestration/generate               crée la campagne + génération
POST /api/orchestration/{id}/sort              tri
POST /api/orchestration/{id}/crack             crackage (corpus, threads)
POST /api/orchestration/{id}/report            rapport (finalisation)
```

## Desktop

Onglet **« Slurm »** : tableau étape / job / définitif / état / durée /
code / sorties, bouton « Actualiser l'état Slurm », double-clic → sortie
`.out/.err` dans l'onglet Fichier.

Onglet **« Pilotage »** : formulaire des paramètres de génération
(algorithme, alphabet, longueurs, chaînes, threads, workers) puis quatre
gros boutons séquentiels **1. GÉNÉRER → 2. TRIER → 3. CRACKER → 4. RAPPORT**.
Chaque soumission affiche l'identifiant Slurm récupéré ; la campagne créée
est sélectionnée automatiquement (arborescence, qualité, Slurm). Champ
« Corpus » pour le crackage.

## Tests

- `SlurmJobParserTest`, `SlurmOutputParsersTest` (common) : artefacts des
  campagnes réelles, formats squeue/sacct, durées Slurm ;
- `SlurmServiceTest` (server) : enrichissement avec squeue/sacct simulés,
  repli sans Slurm, garde-fous de la soumission ;
- `OrchestrationServiceTest` (server) : création de campagne en simulation
  (metadata, charset, statuts, ids), enchaînement des étapes, découverte
  par le localisateur, validation des paramètres, numérotation sans
  collision, calcul de l'espace.
