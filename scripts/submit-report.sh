#!/bin/bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib-mirage.sh"

# Usage: submit-report.sh CAMPAIGN_DIR
# Exécution directe (pas de Slurm) : contrôle de cohérence, vérifications
# natives (rtsort --verify, rcrack --check-corpus) et agrégation des
# métriques. Statut global : VALIDATED ou INVALID.
# Environnement:
#   MIRAGE_REPORT_FORCE=1   rapporter même si l'étape crack n'est pas COMPLETED

if (( $# != 1 )); then
    echo "Usage: $0 CAMPAIGN_DIR" >&2
    exit 1
fi

JOB=$(cd "$1" && pwd)
mirage_require_file "$JOB/metadata.json"

if [[ "${MIRAGE_REPORT_FORCE:-0}" != "1" ]]; then
    mirage_require_status "$JOB/status-crack" COMPLETED
fi

STEP=report
START_NS=$(date +%s%N)
START_UTC=$(date -u +%Y-%m-%dT%H:%M:%SZ)

# Retrait des liens Prometheus de l'étape cassage (dernier instantané collecté)
rm -f "${MIRAGE_METRICS_LINK_ROOT:-/srv/cluster/results/metrics-active}/crack/$(basename "$JOB")-rank"*.prom

mirage_set_status "$JOB/status-$STEP" RUNNING
mirage_set_status "$JOB/status" RUNNING

mkdir -p "$JOB/report"

NATIVE_ARGS=()
if [[ -x "$MIRAGE_BIN_DIR/rtsort" && -x "$MIRAGE_BIN_DIR/rcrack" ]]; then
    NATIVE_ARGS=(--native --bin-dir "$MIRAGE_BIN_DIR")
else
    mirage_log "binaires absents de $MIRAGE_BIN_DIR : vérifications natives désactivées"
fi

CHECK_CODE=0
python3 "$MIRAGE_SCRIPTS/check-campaign.py" "$JOB" \
    --out-check "$JOB/report/check-report.json" \
    --out-report "$JOB/report/campaign-report.json" \
    "${NATIVE_ARGS[@]}" || CHECK_CODE=$?

END_NS=$(date +%s%N)
END_UTC=$(date -u +%Y-%m-%dT%H:%M:%SZ)
ELAPSED=$(mirage_elapsed "$START_NS" "$END_NS")
CRACK_STATE=$(cat "$JOB/status-crack" 2>/dev/null || true)

if (( CHECK_CODE == 0 )); then
    if [[ "$CRACK_STATE" == "COMPLETED" ]]; then
        STATE=VALIDATED
    else
        STATE=PARTIAL
    fi
else
    STATE=INVALID
fi

mirage_set_status "$JOB/status-$STEP" COMPLETED
mirage_set_status "$JOB/status" "$STATE"
mirage_execution_write "$JOB/execution-$STEP.json" \
    "$START_UTC" "$END_UTC" "$ELAPSED" "$CHECK_CODE" "$STATE"

echo "Campagne : $(basename "$JOB")"
echo "Statut   : $STATE (check-campaign.py exit $CHECK_CODE)"
echo "Rapport  : $JOB/report/"

exit "$CHECK_CODE"
