#!/bin/bash
set -euo pipefail
# lib-mirage.sh : chargé depuis le partage NFS ($MIRAGE_SCRIPTS). Le script
# batch est spoolé par Slurm sur le nœud : ${BASH_SOURCE[0]} pointe vers le
# spool, pas vers le dépôt des scripts.
source "${MIRAGE_SCRIPTS:-/srv/cluster/mirage/scripts}/lib-mirage.sh"

# rainbow.sbatch — étape génération : un worker par tâche (rtgen)
# Variables attendues : MIRAGE_JOB_DIR, MIRAGE_HASH, MIRAGE_CHARSET,
#   MIRAGE_MIN, MIRAGE_MAX, MIRAGE_INDEX, MIRAGE_LENGTH, MIRAGE_COUNT,
#   MIRAGE_THREADS, MIRAGE_MEMORY_LIMIT_MIB, MIRAGE_PROMETHEUS,
#   MIRAGE_METRICS_INTERVAL, MIRAGE_BIN_DIR

JOB="$MIRAGE_JOB_DIR"
STEP=gen

mirage_finalize_setup "$JOB" "$STEP"
mirage_set_status "$JOB/status-$STEP" RUNNING
mirage_set_status "$JOB/status" RUNNING

srun --kill-on-bad-exit=1 bash -c '
    set -euo pipefail

    RANK=$SLURM_PROCID
    DIR="$MIRAGE_JOB_DIR/worker-$RANK"
    START=$((RANK * MIRAGE_COUNT))

    cd "$DIR"
    cp "$MIRAGE_BIN_DIR/charset.txt" .

    # Exposition Prometheus : un lien par worker dans le répertoire surveillé
    # par Alloy (textfile). Le lien est retiré par la soumission suivante,
    # une fois le dernier instantané (succès) collecté.
    LINK=""
    if [[ "${MIRAGE_PROMETHEUS:-0}" == "1" ]]; then
        LINK_DIR="${MIRAGE_METRICS_LINK_ROOT:-/srv/cluster/results/metrics-active}/gen"
        mkdir -p "$LINK_DIR"
        LINK="$LINK_DIR/$(basename "$MIRAGE_JOB_DIR")-rank${RANK}.prom"
        ln -sfn "$DIR/metrics.prom" "$LINK"
    fi

    TABLE="${MIRAGE_HASH}_${MIRAGE_CHARSET}#${MIRAGE_MIN}-${MIRAGE_MAX}_${MIRAGE_INDEX}_${MIRAGE_LENGTH}x${MIRAGE_COUNT}_0.start${START}.rt"

    ARGS=(
        "$MIRAGE_HASH" "$MIRAGE_CHARSET" "$MIRAGE_MIN" "$MIRAGE_MAX" "$MIRAGE_INDEX"
        "$MIRAGE_LENGTH" "$MIRAGE_COUNT" 0
        --start-chain "$START"
        --coverage
        --threads "$MIRAGE_THREADS"
        --memory-limit "$MIRAGE_MEMORY_LIMIT_MIB"
        --metrics-json metrics.json
    )

    if [[ "$MIRAGE_PROMETHEUS" == "1" ]]; then
        ARGS+=(--metrics-file metrics.prom
               --metrics-interval "${MIRAGE_METRICS_INTERVAL:-5}"
               --metrics-per-thread)
    fi

    if [[ -f "$TABLE" ]]; then
        ARGS+=(--resume)
    fi

    "$MIRAGE_BIN_DIR/rtgen" "${ARGS[@]}" > rtgen.log 2>&1
    echo "worker-$RANK ($(hostname)): génération terminée"
    [[ -z "$LINK" ]] || echo "métriques: $LINK"
'
