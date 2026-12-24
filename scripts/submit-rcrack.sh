#!/bin/bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib-mirage.sh"

# Usage: submit-rcrack.sh CAMPAIGN_DIR [CORPUS_FILE] [THREADS]
# Environnement:
#   MIRAGE_HASHFILE=...      mode -l (liste de hashes, mono-thread)
#   MIRAGE_BATCH_SIZE        taille de lot corpus (défaut 512)
#   MIRAGE_MEMORY_LIMIT_MIB  budget mémoire du moteur (défaut 5120 MiB)
#   MIRAGE_TIME_LIMIT        limite Slurm (défaut 00:30:00)

if (( $# < 1 || $# > 3 )); then
    echo "Usage: $0 CAMPAIGN_DIR [CORPUS_FILE] [THREADS]" >&2
    exit 1
fi

JOB=$(cd "$1" && pwd)
mirage_require_file "$JOB/metadata.json"

mirage_require_status "$JOB/status-sort" COMPLETED
mirage_require_exec "$MIRAGE_BIN_DIR/rcrack"

# Retrait des liens Prometheus de l'étape tri (dernier instantané collecté)
rm -f "${MIRAGE_METRICS_LINK_ROOT:-/srv/cluster/results/metrics-active}/sort/$(basename "$JOB")-rank"*.prom

# Identité de la campagne
MIRAGE_HASH=$(mirage_metadata_get "$JOB" algorithm)
MIRAGE_CHARSET=$(mirage_metadata_get "$JOB" charset)
MIRAGE_MIN=$(mirage_metadata_get "$JOB" plaintext_min)
MIRAGE_MAX=$(mirage_metadata_get "$JOB" plaintext_max)
MIRAGE_INDEX=$(mirage_metadata_get "$JOB" index)
MIRAGE_LENGTH=$(mirage_metadata_get "$JOB" chain_length)
MIRAGE_COUNT=$(mirage_metadata_get "$JOB" chains_per_worker)
MIRAGE_WORKERS=$(mirage_metadata_get "$JOB" workers)

(( MIRAGE_WORKERS >= 1 )) || mirage_die "workers invalide dans metadata.json"

# Tables triées (une par worker) : le worker i crackera SA table (worker-i)
for ((i = 0; i < MIRAGE_WORKERS; i++)); do
    TABLE="${MIRAGE_HASH}_${MIRAGE_CHARSET}#${MIRAGE_MIN}-${MIRAGE_MAX}_${MIRAGE_INDEX}_${MIRAGE_LENGTH}x${MIRAGE_COUNT}_0.start$((i * MIRAGE_COUNT)).rt"
    mirage_require_file "$JOB/worker-$i/$TABLE"
done
mirage_require_file "$MIRAGE_SCRIPTS/merge-crack.py"

# Mode corpus (défaut) ou liste de hashes (-l)
if [[ -n "${MIRAGE_HASHFILE:-}" ]]; then
    mirage_require_file "$MIRAGE_HASHFILE"
    THREADS=1
    CORPUS_MODE=0
else
    CORPUS_MODE=1
    if (( $# >= 2 )); then
        mirage_require_file "$2"
        cp "$2" "$JOB/references.txt"
    fi
    mirage_require_file "$JOB/references.txt"
    if (( $# == 3 )); then
        THREADS=$3
        mirage_require_uint "$THREADS" "THREADS"
    else
        THREADS=$(mirage_metadata_get "$JOB" threads_per_worker 4)
    fi
    (( THREADS <= MIRAGE_MAX_THREADS )) || mirage_die "THREADS ($THREADS) dépasse le maximum ($MIRAGE_MAX_THREADS)"

    # Enregistrer l'identité du corpus dans les métadonnées
    CORPUS_SHA=$(sha256sum "$JOB/references.txt" | cut -d' ' -f1)
    CORPUS_ROWS=$(wc -l < "$JOB/references.txt")
    (( CORPUS_ROWS >= 1 )) || mirage_die "corpus vide: $JOB/references.txt"
    mirage_metadata_set "$JOB" corpus \
        "{\"path\": \"references.txt\", \"sha256\": \"$CORPUS_SHA\", \"rows\": $CORPUS_ROWS}"
fi

# Un seul mode par campagne : refuser le mélange d'artefacts dans crack/
for ((i = 0; i < MIRAGE_WORKERS; i++)); do
    WD="$JOB/crack/worker-$i"
    [[ -d "$WD" ]] || continue
    if (( CORPUS_MODE == 1 )); then
        [[ -f "$WD/rcrack.log" && ! -f "$WD/results.csv" ]] &&
            mirage_die "artefacts d'un run -l dans crack/worker-$i — purger crack/ (rm -rf \"$JOB/crack\")"
    else
        [[ -f "$WD/results.csv" || -f "$WD/results.csv.state" ]] &&
            mirage_die "artefacts d'un run corpus dans crack/worker-$i — purger crack/ (rm -rf \"$JOB/crack\")"
    fi
done

# Mode de cassage : réparti par table (une tâche rcrack par worker)
mirage_metadata_set "$JOB" crack_mode '"distributed-per-table"'

export MIRAGE_JOB_DIR="$JOB"
export MIRAGE_THREADS="$THREADS"
export MIRAGE_HASH="$MIRAGE_HASH"
export MIRAGE_CHARSET="$MIRAGE_CHARSET"
export MIRAGE_MIN="$MIRAGE_MIN"
export MIRAGE_MAX="$MIRAGE_MAX"
export MIRAGE_INDEX="$MIRAGE_INDEX"
export MIRAGE_LENGTH="$MIRAGE_LENGTH"
export MIRAGE_COUNT="$MIRAGE_COUNT"
export MIRAGE_WORKERS="$MIRAGE_WORKERS"
export MIRAGE_CORPUS_MODE="$CORPUS_MODE"
export MIRAGE_HASHFILE="${MIRAGE_HASHFILE:-}"

echo PREPARED > "$JOB/status-crack"

SLURM_ID=$(mirage_sbatch crack rcrack.sbatch "$(basename "$JOB")-crack" \
    "$MIRAGE_WORKERS" "$MIRAGE_WORKERS" "$THREADS")

echo "Campagne : $(basename "$JOB")"
echo "Slurm ID : $SLURM_ID"
if (( CORPUS_MODE == 1 )); then
    echo "Mode     : corpus réparti ($CORPUS_ROWS références, $MIRAGE_WORKERS workers × $THREADS threads)"
else
    echo "Mode     : liste de hashes répartie (-l, $MIRAGE_WORKERS workers × 1 thread)"
fi
