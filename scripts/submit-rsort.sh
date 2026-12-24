#!/bin/bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib-mirage.sh"

# Usage: submit-rsort.sh CAMPAIGN_DIR [THREADS]
# Environnement:
#   MIRAGE_SORT_VERIFY=1    rtsort --verify seul (contrôle sans modification)
#   MIRAGE_MEMORY_LIMIT_MIB budget mémoire du moteur (défaut 5120 MiB)
#   MIRAGE_TIME_LIMIT       limite Slurm (défaut 00:30:00)

if (( $# < 1 || $# > 2 )); then
    echo "Usage: $0 CAMPAIGN_DIR [THREADS]" >&2
    exit 1
fi

JOB=$(cd "$1" && pwd)
mirage_require_file "$JOB/metadata.json"

if (( $# == 2 )); then
    THREADS=$2
    mirage_require_uint "$THREADS" "THREADS"
else
    THREADS=$(mirage_metadata_get "$JOB" threads_per_worker 4)
fi
(( THREADS <= MIRAGE_MAX_THREADS )) || mirage_die "THREADS ($THREADS) dépasse le maximum ($MIRAGE_MAX_THREADS)"

mirage_require_status "$JOB/status-gen" COMPLETED
mirage_require_exec "$MIRAGE_BIN_DIR/rtsort"

# Retrait des liens Prometheus de l'étape génération (dernier instantané collecté)
rm -f "${MIRAGE_METRICS_LINK_ROOT:-/srv/cluster/results/metrics-active}/gen/$(basename "$JOB")-rank"*.prom

# Identité de la campagne
export MIRAGE_JOB_DIR="$JOB"
export MIRAGE_THREADS="$THREADS"

MIRAGE_HASH=$(mirage_metadata_get "$JOB" algorithm)
MIRAGE_CHARSET=$(mirage_metadata_get "$JOB" charset)
MIRAGE_MIN=$(mirage_metadata_get "$JOB" plaintext_min)
MIRAGE_MAX=$(mirage_metadata_get "$JOB" plaintext_max)
MIRAGE_INDEX=$(mirage_metadata_get "$JOB" index)
MIRAGE_LENGTH=$(mirage_metadata_get "$JOB" chain_length)
MIRAGE_COUNT=$(mirage_metadata_get "$JOB" chains_per_worker)
MIRAGE_WORKERS=$(mirage_metadata_get "$JOB" workers)

export MIRAGE_HASH MIRAGE_CHARSET MIRAGE_MIN MIRAGE_MAX MIRAGE_INDEX
export MIRAGE_LENGTH MIRAGE_COUNT MIRAGE_WORKERS

(( MIRAGE_WORKERS >= 1 )) || mirage_die "workers invalide dans metadata.json"
(( MIRAGE_WORKERS <= MIRAGE_MAX_WORKERS )) || mirage_die "workers ($MIRAGE_WORKERS) dépasse le maximum"

# Chaque worker doit avoir sa table scellée
for ((i = 0; i < MIRAGE_WORKERS; i++)); do
    TABLE="${MIRAGE_HASH}_${MIRAGE_CHARSET}#${MIRAGE_MIN}-${MIRAGE_MAX}_${MIRAGE_INDEX}_${MIRAGE_LENGTH}x${MIRAGE_COUNT}_0.start$((i * MIRAGE_COUNT)).rt"
    mirage_require_file "$JOB/worker-$i/$TABLE"
    mirage_require_file "$JOB/worker-$i/$TABLE.integrity"
done

echo PREPARED > "$JOB/status-sort"

SLURM_ID=$(mirage_sbatch sort rsort.sbatch "$(basename "$JOB")-sort" "$MIRAGE_WORKERS" "$MIRAGE_WORKERS" "$THREADS")

echo "Campagne : $(basename "$JOB")"
echo "Slurm ID : $SLURM_ID"
