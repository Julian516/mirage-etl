#!/bin/bash
set -euo pipefail
# lib-mirage.sh : chargé depuis le partage NFS ($MIRAGE_SCRIPTS). Le script
# batch est spoolé par Slurm sur le nœud : ${BASH_SOURCE[0]} pointe vers le
# spool, pas vers le dépôt des scripts.
source "${MIRAGE_SCRIPTS:-/srv/cluster/mirage/scripts}/lib-mirage.sh"

# rcrack.sbatch — étape cassage réparti : une tâche rcrack par worker,
# chaque tâche cracke la table de son worker (corpus complet), puis fusion.
# Variables attendues : MIRAGE_JOB_DIR, MIRAGE_THREADS, MIRAGE_HASH,
#   MIRAGE_CHARSET, MIRAGE_MIN, MIRAGE_MAX, MIRAGE_INDEX, MIRAGE_LENGTH,
#   MIRAGE_COUNT, MIRAGE_CORPUS_MODE (0/1), MIRAGE_HASHFILE,
#   MIRAGE_BATCH_SIZE, MIRAGE_MEMORY_LIMIT_MIB, MIRAGE_BIN_DIR

JOB="$MIRAGE_JOB_DIR"
STEP=crack

mirage_finalize_setup "$JOB" "$STEP"
mirage_set_status "$JOB/status-$STEP" RUNNING
mirage_set_status "$JOB/status" RUNNING

mkdir -p "$JOB/crack"

srun --kill-on-bad-exit=1 bash -c '
    set -euo pipefail

    RANK=$SLURM_PROCID
    WDIR="$MIRAGE_JOB_DIR/crack/worker-$RANK"
    mkdir -p "$WDIR"
    cd "$MIRAGE_JOB_DIR"

    TABLE="worker-$RANK/${MIRAGE_HASH}_${MIRAGE_CHARSET}#${MIRAGE_MIN}-${MIRAGE_MAX}_${MIRAGE_INDEX}_${MIRAGE_LENGTH}x${MIRAGE_COUNT}_0.start$((RANK * MIRAGE_COUNT)).rt"

    ARGS=("$TABLE")

    if [[ "$MIRAGE_CORPUS_MODE" == "1" ]]; then
        ARGS+=(
            --test-plains "$MIRAGE_JOB_DIR/references.txt"
            --results "crack/worker-$RANK/results.csv"
            --batch-size "${MIRAGE_BATCH_SIZE:-512}"
            --threads "$MIRAGE_THREADS"
        )
        # Checkpoint présent → reprise du lot interrompu (rcrack exige --resume)
        if [[ -f "crack/worker-$RANK/results.csv.state" ]]; then
            ARGS+=(--resume)
        fi
    else
        if (( MIRAGE_THREADS != 1 )); then
            echo "worker-$RANK: mode -l: THREADS doit valoir 1 (contrainte du moteur)" >&2
            exit 1
        fi
        ARGS+=( -l "$MIRAGE_HASHFILE" )
    fi

    ARGS+=(
        --memory-limit "$MIRAGE_MEMORY_LIMIT_MIB"
        --metrics-json "crack/worker-$RANK/metrics.json"
    )

    # Exposition Prometheus : un lien par worker (retiré par la soumission
    # report, après collecte du dernier instantané).
    LINK=""
    if [[ "${MIRAGE_PROMETHEUS:-0}" == "1" ]]; then
        ARGS+=(--metrics-file "crack/worker-$RANK/metrics.prom"
               --metrics-interval "${MIRAGE_METRICS_INTERVAL:-5}")
        LINK_DIR="${MIRAGE_METRICS_LINK_ROOT:-/srv/cluster/results/metrics-active}/crack"
        mkdir -p "$LINK_DIR"
        LINK="$LINK_DIR/$(basename "$MIRAGE_JOB_DIR")-rank${RANK}.prom"
        ln -sfn "$MIRAGE_JOB_DIR/crack/worker-$RANK/metrics.prom" "$LINK"
    fi

    # stdbuf -oL : sortie ligne par ligne, non bufferisée — rcrack.log garde la
    # trace même si Slurm tue le job (TIME LIMIT) avant la fin.
    stdbuf -oL "$MIRAGE_BIN_DIR/rcrack" "${ARGS[@]}" > "crack/worker-$RANK/rcrack.log" 2>&1
    echo "worker-$RANK ($(hostname)): cassage terminé"
    [[ -z "$LINK" ]] || echo "métriques: $LINK"
'

# Fusion des résultats des workers (« found » gagne) + agrégation des
# métriques + concaténation des journaux. Échoue si les workers ne couvrent
# pas les mêmes lignes : pas de résultat partiel publié.
python3 "$MIRAGE_SCRIPTS/merge-crack.py" "$JOB"
echo "fusion terminée sur $(hostname)"
