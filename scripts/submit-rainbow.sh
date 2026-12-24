#!/bin/bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib-mirage.sh"

# Usage: submit-rainbow.sh HASH CHARSET MINLEN MAXLEN INDEX CHAIN_LENGTH CHAINS_PER_WORKER [THREADS] [NODES]
# Exemple: submit-rainbow.sh argon2idm4t2p1 loweralpha 5 5 0 100 7000 4 7
# Environnement:
#   MIRAGE_PROMETHEUS=1         active l'instantané Prometheus par worker
#   MIRAGE_METRICS_INTERVAL     intervalle de publication (défaut 5 s)
#   MIRAGE_MEMORY_LIMIT_MIB     budget mémoire du moteur (défaut 5120 MiB)
#   MIRAGE_TIME_LIMIT           limite Slurm (défaut 00:30:00)

if (( $# < 7 || $# > 9 )); then
    echo "Usage: $0 HASH CHARSET MINLEN MAXLEN INDEX CHAIN_LENGTH CHAINS_PER_WORKER [THREADS] [NODES]" >&2
    exit 1
fi

HASH=$1
CHARSET=$2
MINLEN=$3
MAXLEN=$4
INDEX=$5
CHAIN_LENGTH=$6
COUNT=$7
THREADS=${8:-4}
NODES=${9:-7}

mirage_require_ident "$HASH" "HASH"
mirage_require_ident "$CHARSET" "CHARSET"

for value in "$MINLEN" "$MAXLEN" "$CHAIN_LENGTH" "$COUNT" "$THREADS" "$NODES"; do
    mirage_require_uint "$value" "numérique"
done
[[ "$INDEX" =~ ^[0-9]+$ ]] || mirage_die "paramètre invalide INDEX: '$INDEX' (entier >= 0 attendu)"

(( MINLEN <= MAXLEN )) || mirage_die "MINLEN ($MINLEN) doit être <= MAXLEN ($MAXLEN)"
(( THREADS <= MIRAGE_MAX_THREADS )) || mirage_die "THREADS ($THREADS) dépasse le maximum ($MIRAGE_MAX_THREADS)"
(( NODES <= MIRAGE_MAX_WORKERS )) || mirage_die "NODES ($NODES) dépasse le maximum ($MIRAGE_MAX_WORKERS)"

mirage_require_exec "$MIRAGE_BIN_DIR/rtgen"
mirage_require_file "$MIRAGE_BIN_DIR/charset.txt"
mirage_require_file "$MIRAGE_SCRIPTS/rainbow.sbatch"

# Espace étudié = somme |CHARSET|^l pour l dans [MINLEN..MAXLEN]
SPACE=$(mirage_space "$CHARSET" "$MINLEN" "$MAXLEN" "$MIRAGE_BIN_DIR/charset.txt") \
    || mirage_die "alphabet '$CHARSET' introuvable dans $MIRAGE_BIN_DIR/charset.txt"
(( COUNT * NODES <= SPACE )) || mirage_die "COUNT*NODES ($((COUNT * NODES))) dépasse l'espace étudié ($SPACE)"

# Allocation du numéro de campagne sous verrou
exec 9>"$MIRAGE_ROOT/.job-id.lock"
flock -x 9
NEXT=$(mirage_next_campaign_number)
STAMP=$(date -u +%Y%m%dT%H%M%SZ)
CAMPAIGN="job-${NEXT}_${HASH}_L${CHAIN_LENGTH}_M${COUNT}_${STAMP}"
JOB="$MIRAGE_ROOT/$CAMPAIGN"

# mkdir échoue si un autre processus a déjà réservé l'identifiant
mkdir "$JOB"
for ((i = 0; i < NODES; i++)); do
    mkdir "$JOB/worker-$i"
done
flock -u 9

cp "$MIRAGE_BIN_DIR/charset.txt" "$JOB/charset.txt"
echo PREPARED > "$JOB/status"

# Métadonnées de campagne
export MIRAGE_METADATA_JOB="$JOB"
export MIRAGE_METADATA_HASH="$HASH"
export MIRAGE_METADATA_CHARSET="$CHARSET"
export MIRAGE_METADATA_MIN="$MINLEN"
export MIRAGE_METADATA_MAX="$MAXLEN"
export MIRAGE_METADATA_INDEX="$INDEX"
export MIRAGE_METADATA_SPACE="$SPACE"
export MIRAGE_METADATA_LENGTH="$CHAIN_LENGTH"
export MIRAGE_METADATA_COUNT="$COUNT"
export MIRAGE_METADATA_THREADS="$THREADS"
export MIRAGE_METADATA_NODES="$NODES"
export MIRAGE_METADATA_TIME_LIMIT="$MIRAGE_TIME_LIMIT"
export MIRAGE_METADATA_MEM="$MIRAGE_MEMORY_LIMIT_MIB"
export MIRAGE_METADATA_PROM="$MIRAGE_PROMETHEUS"
export MIRAGE_METADATA_INTERVAL="$MIRAGE_METRICS_INTERVAL"
export MIRAGE_METADATA_BIN="$MIRAGE_BIN_DIR"
export MIRAGE_METADATA_REPO="$MIRAGE_GIT_REPO"

python3 - <<'PY'
import hashlib
import json
import os
import subprocess
from datetime import datetime, timezone
from pathlib import Path

e = os.environ
bin_dir = Path(e["MIRAGE_METADATA_BIN"])
job = Path(e["MIRAGE_METADATA_JOB"])

binaries = {}
for name in ("rtgen", "rtsort", "rcrack", "rtdump"):
    path = bin_dir / name
    binaries[name + "_sha256"] = (
        hashlib.sha256(path.read_bytes()).hexdigest() if path.is_file() else None
    )

commit = None
branch = None
repo = Path(e["MIRAGE_METADATA_REPO"])
if (repo / ".git").exists():
    try:
        commit = subprocess.check_output(
            ["git", "-C", str(repo), "rev-parse", "HEAD"], text=True
        ).strip() or None
    except (OSError, subprocess.CalledProcessError):
        pass
    try:
        branch = subprocess.check_output(
            ["git", "-C", str(repo), "rev-parse", "--abbrev-ref", "HEAD"], text=True
        ).strip() or None
    except (OSError, subprocess.CalledProcessError):
        pass

count = int(e["MIRAGE_METADATA_COUNT"])
workers = int(e["MIRAGE_METADATA_NODES"])

metadata = {
    "campaign_id": job.name,
    "created_utc": datetime.now(timezone.utc).isoformat(),
    "engine": {"git_commit": commit, "git_branch": branch},
    "binaries_sha256": binaries,
    "algorithm": e["MIRAGE_METADATA_HASH"],
    "charset": e["MIRAGE_METADATA_CHARSET"],
    "plaintext_min": int(e["MIRAGE_METADATA_MIN"]),
    "plaintext_max": int(e["MIRAGE_METADATA_MAX"]),
    "index": int(e["MIRAGE_METADATA_INDEX"]),
    "space": int(e["MIRAGE_METADATA_SPACE"]),
    "chain_length": int(e["MIRAGE_METADATA_LENGTH"]),
    "chains_per_worker": count,
    "total_chains": count * workers,
    "threads_per_worker": int(e["MIRAGE_METADATA_THREADS"]),
    "workers": workers,
    "start_chain_rule": "rank * chains_per_worker",
    "coverage": True,
    "time_limit": e["MIRAGE_METADATA_TIME_LIMIT"],
    "memory_limit_mib": int(e["MIRAGE_METADATA_MEM"]),
    "telemetry": {
        "metrics_json": True,
        "prometheus": e["MIRAGE_METADATA_PROM"] == "1",
        "interval_seconds": int(e["MIRAGE_METADATA_INTERVAL"]),
    },
    "corpus": None,
}

(job / "metadata.json").write_text(json.dumps(metadata, indent=2) + "\n")
PY

# Variables d'environnement de l'étape gen
export MIRAGE_JOB_DIR="$JOB"
export MIRAGE_HASH="$HASH"
export MIRAGE_CHARSET="$CHARSET"
export MIRAGE_MIN="$MINLEN"
export MIRAGE_MAX="$MAXLEN"
export MIRAGE_INDEX="$INDEX"
export MIRAGE_LENGTH="$CHAIN_LENGTH"
export MIRAGE_COUNT="$COUNT"
export MIRAGE_THREADS="$THREADS"
export MIRAGE_NODES="$NODES"

echo PREPARED > "$JOB/status-gen"

SLURM_ID=$(mirage_sbatch gen rainbow.sbatch "$CAMPAIGN-gen" "$NODES" "$NODES" "$THREADS")

echo "Campagne : $CAMPAIGN"
echo "Slurm ID : $SLURM_ID"
echo "Dossier  : $JOB"
