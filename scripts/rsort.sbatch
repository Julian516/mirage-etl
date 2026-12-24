#!/bin/bash
set -euo pipefail
# lib-mirage.sh : chargé depuis le partage NFS ($MIRAGE_SCRIPTS). Le script
# batch est spoolé par Slurm sur le nœud : ${BASH_SOURCE[0]} pointe vers le
# spool, pas vers le dépôt des scripts.
source "${MIRAGE_SCRIPTS:-/srv/cluster/mirage/scripts}/lib-mirage.sh"

# rsort.sbatch — étape tri : une table par tâche (rtsort)
# Variables attendues : MIRAGE_JOB_DIR, MIRAGE_HASH, MIRAGE_CHARSET,
#   MIRAGE_MIN, MIRAGE_MAX, MIRAGE_INDEX, MIRAGE_LENGTH, MIRAGE_COUNT,
#   MIRAGE_THREADS, MIRAGE_MEMORY_LIMIT_MIB, MIRAGE_SORT_VERIFY, MIRAGE_BIN_DIR

JOB="$MIRAGE_JOB_DIR"
STEP=sort

mirage_finalize_setup "$JOB" "$STEP"
mirage_set_status "$JOB/status-$STEP" RUNNING
mirage_set_status "$JOB/status" RUNNING

srun --kill-on-bad-exit=1 bash -c '
    set -euo pipefail

    RANK=$SLURM_PROCID
    DIR="$MIRAGE_JOB_DIR/worker-$RANK"
    START=$((RANK * MIRAGE_COUNT))

    cd "$DIR"
    TABLE="${MIRAGE_HASH}_${MIRAGE_CHARSET}#${MIRAGE_MIN}-${MIRAGE_MAX}_${MIRAGE_INDEX}_${MIRAGE_LENGTH}x${MIRAGE_COUNT}_0.start${START}.rt"

    # Exposition Prometheus : un lien par worker (retiré par la soumission
    # suivante, après collecte du dernier instantané).
    LINK=""
    METRICS_FILE="sort-metrics.prom"
    if [[ "${MIRAGE_SORT_VERIFY:-0}" == "1" ]]; then
        METRICS_FILE="sort-verify-metrics.prom"
    fi
    if [[ "${MIRAGE_PROMETHEUS:-0}" == "1" ]]; then
        LINK_DIR="${MIRAGE_METRICS_LINK_ROOT:-/srv/cluster/results/metrics-active}/sort"
        mkdir -p "$LINK_DIR"
        LINK="$LINK_DIR/$(basename "$MIRAGE_JOB_DIR")-rank${RANK}.prom"
        ln -sfn "$DIR/$METRICS_FILE" "$LINK"
    fi

    if [[ "${MIRAGE_SORT_VERIFY:-0}" == "1" ]]; then
        ARGS=("$TABLE" --verify --metrics-json sort-verify-metrics.json)
        if [[ "${MIRAGE_PROMETHEUS:-0}" == "1" ]]; then
            ARGS+=(--metrics-file sort-verify-metrics.prom
                   --metrics-interval "${MIRAGE_METRICS_INTERVAL:-5}")
        fi
        "$MIRAGE_BIN_DIR/rtsort" "${ARGS[@]}" > sort-verify.log 2>&1
        echo "worker-$RANK ($(hostname)): table vérifiée"
    else
        ARGS=("$TABLE" --resume
              --threads "$MIRAGE_THREADS"
              --memory-limit "$MIRAGE_MEMORY_LIMIT_MIB"
              --metrics-json sort-metrics.json)
        if [[ "${MIRAGE_PROMETHEUS:-0}" == "1" ]]; then
            ARGS+=(--metrics-file sort-metrics.prom
                   --metrics-interval "${MIRAGE_METRICS_INTERVAL:-5}")
        fi
        "$MIRAGE_BIN_DIR/rtsort" "${ARGS[@]}" > sort.log 2>&1
        echo "worker-$RANK ($(hostname)): table triée"
    fi
    [[ -z "$LINK" ]] || echo "métriques: $LINK"
'
