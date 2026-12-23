# Mise en prod — métriques Prometheus rtgen/rtsort/rcrack → Grafana

**État du code** : commits `3ef149e` + `a961f2c` sur `audit/prod-hardening-20261210`
(dépôt local `~/Documents/rainbowcrack-ng`). rtgen inchangé ; rtsort et rcrack
acceptent maintenant `--metrics-file` / `--metrics-interval` et publient des
instantanés Prometheus comme rtgen.

## 0. Pousser le code vers GitHub (depuis ton poste)

```bash
cd ~/Documents/rainbowcrack-ng
git push origin audit/prod-hardening-20261210
```

## 1. Déployer le moteur sur hpc-master

```bash
ssh hpc-master
cd ~/RainbowCrack-NG-Extended-audit
git fetch origin && git pull --ff-only
git log -1 --oneline            # attendu : a961f2c

cd src
make clean && make -j4 all
make check-runtime check-telemetry check-rtgen check-argon2id   # tout doit passer

# Aucun job en cours ?
squeue -u mirage

# Backup puis installation sous les noms « nus » (les scripts appellent
# $MIRAGE_BIN_DIR/rtgen, rtsort, rcrack — sans suffixe)
sudo cp -a /srv/cluster/mirage/bin /srv/cluster/mirage/bin.backup-$(date +%Y%m%d-%H%M%S)
sudo install -o mirage -g mirage -m 755 rtgen rtsort rcrack rtdump /srv/cluster/mirage/bin/
sudo install -o mirage -g mirage -m 644 charset.txt /srv/cluster/mirage/bin/

sha256sum /srv/cluster/mirage/bin/{rtgen,rtsort,rcrack}
/srv/cluster/mirage/bin/rtgen --version
```

## 2. Déployer les scripts ETL mis à jour

Transférer depuis ton poste (adapter l'utilisateur SSH) :

```bash
# depuis WSL / ton poste
scp -r ~/Documents/mirage-etl/scripts/*.sh ~/Documents/mirage-etl/scripts/*.sbatch \
    hpc-master:/tmp/scripts-new/
```

Puis sur hpc-master :

```bash
SCRIPTS=/srv/cluster/mirage/scripts
sudo cp -a "$SCRIPTS" "$SCRIPTS.backup-$(date +%Y%m%d-%H%M%S)"
sudo install -o mirage -g mirage -m 755 /tmp/scripts-new/lib-mirage.sh \
    /tmp/scripts-new/submit-rainbow.sh /tmp/scripts-new/submit-rsort.sh \
    /tmp/scripts-new/submit-rcrack.sh /tmp/scripts-new/submit-report.sh \
    /tmp/scripts-new/check-campaign.py /tmp/scripts-new/merge-crack.py "$SCRIPTS/"
sudo install -o mirage -g mirage -m 644 /tmp/scripts-new/rainbow.sbatch \
    /tmp/scripts-new/rsort.sbatch /tmp/scripts-new/rcrack.sbatch "$SCRIPTS/"
for f in "$SCRIPTS"/lib-mirage.sh "$SCRIPTS"/submit-*.sh "$SCRIPTS"/*.sbatch; do bash -n "$f" || echo "SYNTAXE KO: $f"; done
```

**Activer Prometheus pour tous les jobs** (persistant) :

```bash
grep -q MIRAGE_PROMETHEUS ~mirage/.bashrc || cat >> ~mirage/.bashrc <<'EOF'
export MIRAGE_PROMETHEUS=1
export MIRAGE_METRICS_INTERVAL=5
EOF
```

## 3. Câbler Alloy (contrôleur)

```bash
sudo mkdir -p /srv/cluster/results/metrics-active/{gen,sort,crack}
sudo chown mirage /srv/cluster/results/metrics-active /srv/cluster/results/metrics-active/{gen,sort,crack}
```

Ajouter à `/etc/alloy/config.alloy` le contenu de `alloy-rcng.alloy`
(3 exporters textfile gen/sort/crack, job_name rtgen/rtsort/rcrack,
remote_write vers `http://127.0.0.1:8428/api/v1/write`). Si un remote_write
VictoriaMetrics existe déjà, brancher le `prometheus.relabel "rcng"` sur son
receiver et supprimer le bloc remote_write du fragment.

```bash
sudo alloy validate /etc/alloy/config.alloy && sudo systemctl reload alloy
```

## 4. Grafana (via ton tunnel SSH)

```bash
export GRAFANA_URL=http://127.0.0.1:3000      # ton pont SSH
export GRAFANA_TOKEN="<token service account>"
```

**Datasource** (si `mirage-metrics` n'existe pas encore) :

```bash
curl -fsS -H "Authorization: Bearer $GRAFANA_TOKEN" -H "Content-Type: application/json" \
  -d '{"name":"mirage-metrics","type":"prometheus","url":"http://127.0.0.1:8428","access":"proxy"}' \
  "$GRAFANA_URL/api/datasources"
```

(Si Grafana tourne ailleurs que sur hpc-master, mettre `http://hpc-master:8428`.)

**Importer les 3 dashboards** (schema v2, via API — aucun fichier côté Grafana) :

```bash
for f in grafana/rtsort-dashboard.json grafana/rcrack-dashboard.json <chemin/vers/ton rtgen v2.json>; do
  curl -fsS -H "Authorization: Bearer $GRAFANA_TOKEN" -H "Content-Type: application/json" \
    -d "$(python3 -c "import json,sys; d=json.load(open(sys.argv[1])); print(json.dumps({'dashboard': d, 'overwrite': True}))" "$f")" \
    "$GRAFANA_URL/api/dashboards/db" || echo "ECHEC: $f"
done
```

## 5. Campagne de validation (grandeur réelle, cette nuit)

```bash
# en tant que mirage, avec l'environnement Prometheus activé
export MIRAGE_PROMETHEUS=1

# 1. Génération
submit-rainbow.sh argon2idm4t2p1 loweralpha 5 5 0 100 7000 4 7
# → noter « Dossier : /srv/cluster/results/campaigns/job-N_... »
JOB=/srv/cluster/results/campaigns/job-N_argon2idm4t2p1_L100_M7000_STAMP

# Pendant la génération : vérifier la collecte
curl -fsS 'http://127.0.0.1:8428/api/v1/query?query=up{job=~"rtgen|rtsort|rcrack"}'
curl -fsS 'http://127.0.0.1:8428/api/v1/query?query=sum(rate(mirage_hashes_total[1m]))'

# 2. Tri (quand status-gen == COMPLETED)
submit-rsort.sh "$JOB" 4

# 3. Cassage corpus (préparer references.txt au préalable)
submit-rcrack.sh "$JOB" references.txt 4

# 4. Rapport
submit-report.sh "$JOB"
```

Dashboards : MIRAGE • Génération rtgen (déjà à toi), MIRAGE • Tri rtsort,
MIRAGE • Cassage rcrack. Variables : Collecte (rtgen/rtsort/rcrack),
Algorithme, Campagne, Job Slurm, Nœud.

## Dépannage rapide

| Symptôme | Vérification |
|---|---|
| Dashboard vide | `up{job="rtgen"}` doit valoir 1 ; `node_textfile_scrape_error` doit valoir 0 ; sinon Alloy ne lit pas `metrics-active/*` |
| Liens absents | un `ls -l /srv/cluster/results/metrics-active/gen` pendant un run doit lister un lien par worker |
| Pas de campagne dans les variables | sélectionner une période couvrant le début du job |
| `--metrics-file` refusé | binaires périmés : refaire l'étape 1 (`make clean` d'abord) |
