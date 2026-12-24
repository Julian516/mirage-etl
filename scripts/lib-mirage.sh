#!/bin/bash
# lib-mirage.sh — conventions communes des scripts MIRAGE (Slurm)
# À sourcer par les soumetteurs et les sbatch :
#   source "$(dirname "${BASH_SOURCE[0]}")/lib-mirage.sh"
# Prérequis : bash >= 4, python3, flock, awk, date GNU.

set -euo pipefail

# --- Chemins et ressources (surchargables par l'environnement) ---
# Exportés : les payloads srun héritent de l'environnement du script de job.
export MIRAGE_ROOT="${MIRAGE_ROOT:-/srv/cluster/results/campaigns}"
export MIRAGE_SCRIPTS="${MIRAGE_SCRIPTS:-/srv/cluster/mirage/scripts}"
export MIRAGE_BIN_DIR="${MIRAGE_BIN_DIR:-/srv/cluster/mirage/bin}"
export MIRAGE_GIT_REPO="${MIRAGE_GIT_REPO:-/home/mirage/RainbowCrack-NG-Extended}"
export MIRAGE_PARTITION="${MIRAGE_PARTITION:-compute}"
export MIRAGE_SLURM_MEM="${MIRAGE_SLURM_MEM:-6G}"
export MIRAGE_MEMORY_LIMIT_MIB="${MIRAGE_MEMORY_LIMIT_MIB:-5120}"
export MIRAGE_TIME_LIMIT="${MIRAGE_TIME_LIMIT:-00:30:00}"
export MIRAGE_MAX_WORKERS="${MIRAGE_MAX_WORKERS:-7}"
export MIRAGE_MAX_THREADS="${MIRAGE_MAX_THREADS:-4}"
export MIRAGE_PROMETHEUS="${MIRAGE_PROMETHEUS:-0}"
export MIRAGE_METRICS_INTERVAL="${MIRAGE_METRICS_INTERVAL:-5}"
export MIRAGE_METRICS_LINK_ROOT="${MIRAGE_METRICS_LINK_ROOT:-/srv/cluster/results/metrics-active}"
export MIRAGE_BATCH_SIZE="${MIRAGE_BATCH_SIZE:-512}"
export MIRAGE_SORT_VERIFY="${MIRAGE_SORT_VERIFY:-0}"

# --- Vocabulaire des statuts ---
# PREPARED | RUNNING | COMPLETED | FAILED | INTERRUPTED   (par étape)
# VALIDATED | INVALID                                       (global, rapport)

mirage_log() {
    printf '[%s] %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*" >&2
}

mirage_die() {
    mirage_log "ERREUR: $*"
    exit 1
}

mirage_require_uint() {
    # mirage_require_uint VALUE LABEL
    [[ "$1" =~ ^[1-9][0-9]*$ ]] || mirage_die "paramètre invalide $2: '$1' (entier positif attendu)"
}

mirage_require_ident() {
    # mirage_require_ident VALUE LABEL
    [[ "$1" =~ ^[A-Za-z0-9_-]+$ ]] || mirage_die "paramètre invalide $2: '$1'"
}

mirage_require_file() {
    [[ -f "$1" ]] || mirage_die "fichier manquant: $1"
}

mirage_require_exec() {
    [[ -x "$1" ]] || mirage_die "exécutable manquant: $1"
}

mirage_require_status() {
    # mirage_require_status FILE EXPECTED
    local cur
    cur=$(cat "$1" 2>/dev/null || true)
    [[ "$cur" == "$2" ]] || mirage_die "statut inattendu: $1='$cur' (attendu '$2')"
}

mirage_set_status() {
    # mirage_set_status FILE STATUS
    printf '%s\n' "$2" > "$1"
}

mirage_elapsed() {
    # mirage_elapsed START_NS END_NS → secondes décimales
    LC_ALL=C awk -v s="$1" -v e="$2" 'BEGIN { printf "%.6f", (e - s) / 1000000000 }'
}

mirage_execution_write() {
    # mirage_execution_write PATH STARTED_UTC FINISHED_UTC ELAPSED CODE STATUS
    printf '{"started_utc":"%s","finished_utc":"%s","elapsed_seconds":%s,"exit_code":%d,"status":"%s"}\n' \
        "$2" "$3" "$4" "$5" "$6" > "$1"
}

# Définit START_NS/START_UTC, la fonction finalize() et les traps EXIT/INT/TERM
# pour l'étape courante. À appeler en début de sbatch.
mirage_finalize_setup() {
    # Variables globales : finalize() s'exécute après le retour de cette
    # fonction (trap EXIT) et ne peut pas capturer ses locales.
    MIRAGE_FINALIZE_JOB=$1
    MIRAGE_FINALIZE_STEP=$2
    START_NS=$(date +%s%N)
    START_UTC=$(date -u +%Y-%m-%dT%H:%M:%SZ)
    finalize() {
        local code=$?
        local end_ns end_utc state
        end_ns=$(date +%s%N)
        end_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)
        if (( code == 0 )); then
            state=COMPLETED
        elif (( code >= 128 )); then
            state=INTERRUPTED
        else
            state=FAILED
        fi
        mirage_set_status "$MIRAGE_FINALIZE_JOB/status-$MIRAGE_FINALIZE_STEP" "$state"
        mirage_set_status "$MIRAGE_FINALIZE_JOB/status" "$state"
        mirage_execution_write "$MIRAGE_FINALIZE_JOB/execution-$MIRAGE_FINALIZE_STEP.json" \
            "$START_UTC" "$end_utc" "$(mirage_elapsed "$START_NS" "$end_ns")" "$code" "$state"
        return "$code"
    }
    trap 'exit 130' INT
    trap 'exit 143' TERM
    trap finalize EXIT
}

# --- Lecture / écriture JSON (python3) ---

mirage_metadata_get() {
    # mirage_metadata_get JOB FIELD [DEFAULT] → valeur (echo)
    python3 - "$1" "$2" "${3:-}" <<'PY'
import json, sys
try:
    with open(sys.argv[1] + "/metadata.json", encoding="utf-8") as f:
        data = json.load(f)
except Exception:
    sys.exit(2)
value = data.get(sys.argv[2], sys.argv[3])
if value is None:
    value = ""
print(value)
PY
}

mirage_metadata_set() {
    # mirage_metadata_set JOB FIELD VALUE (valeur JSON brute)
    python3 - "$1" "$2" "$3" <<'PY'
import json, sys
path = sys.argv[1] + "/metadata.json"
with open(path, encoding="utf-8") as f:
    data = json.load(f)
data[sys.argv[2]] = json.loads(sys.argv[3])
with open(path, "w", encoding="utf-8") as f:
    json.dump(data, f, indent=2)
    f.write("\n")
PY
}

# mirage_space CHARSET MIN MAX CHARSET_FILE → espace = somme |C|^l (MIN..MAX)
mirage_space() {
    python3 - "$1" "$2" "$3" "$4" <<'PY'
import re, sys
name, lo, hi, path = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), sys.argv[4]
if name == "byte":
    n = 256
else:
    with open(path, encoding="utf-8", errors="replace") as f:
        text = f.read()
    m = re.search(r"(?m)^\s*" + re.escape(name) + r"\s*=\s*\[([^\]]*)\]\s*$", text)
    if not m:
        sys.exit(2)
    n = len(m.group(1))
print(sum(n ** l for l in range(lo, hi + 1)))
PY
}

# --- Allocation du numéro de campagne (sous verrou par l'appelant) ---

mirage_next_campaign_number() {
    local last=0 path name number
    for path in "$MIRAGE_ROOT"/job-*; do
        [[ -d "$path" ]] || continue
        name=${path##*/}
        if [[ "$name" =~ ^job-([0-9]+)($|_) ]]; then
            number=$((10#${BASH_REMATCH[1]}))
            (( number > last )) && last=$number
        fi
    done
    echo $((last + 1))
}

# --- Soumission Slurm commune ---
# mirage_sbatch SCRIPT_NAME JOBNAME NODES NTASKS CPUS → affiche le Slurm ID,
# écrit $JOB/slurm-<step>-id. Utilise MIRAGE_JOB_DIR et les ressources MIRAGE_*.

mirage_sbatch() {
    local step=$1 script_name=$2 jobname=$3 nodes=$4 ntasks=$5 cpus=$6 out err id
    out="$MIRAGE_JOB_DIR/slurm-${step}-%j.out"
    err="$MIRAGE_JOB_DIR/slurm-${step}-%j.err"
    id=$(sbatch --parsable \
        --job-name="$jobname" \
        --partition="$MIRAGE_PARTITION" \
        --nodes="$nodes" \
        --ntasks="$ntasks" \
        --ntasks-per-node=1 \
        --cpus-per-task="$cpus" \
        --mem="$MIRAGE_SLURM_MEM" \
        --time="$MIRAGE_TIME_LIMIT" \
        --chdir="$MIRAGE_JOB_DIR" \
        --output="$out" \
        --error="$err" \
        --export=ALL \
        "$MIRAGE_SCRIPTS/$script_name") || mirage_die "échec sbatch pour l'étape $step"
    id=${id%%;*}
    echo "$id" > "$MIRAGE_JOB_DIR/slurm-$step-id"
    echo "$id"
}
