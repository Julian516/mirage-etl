#!/bin/bash
# ---------------------------------------------------------------------------
# MIRAGE — déploiement sur le master du cluster
# Usage : ./deploy.sh   (depuis /srv/cluster/mirage)
# Mise à jour du dépôt, reconstruction de l'image de production et
# redémarrage de la pile. Rollback : git checkout <commit précédent> puis ./deploy.sh
# ---------------------------------------------------------------------------
set -euo pipefail
cd "$(dirname "$0")"

if [ ! -f .env ]; then
    echo "ERREUR : .env absent — copiez .env.example vers .env et adaptez-le." >&2
    exit 1
fi

echo "[deploy] mise à jour du dépôt…"
git pull --ff-only

echo "[deploy] reconstruction et redémarrage…"
docker compose -f compose.prod.yml up -d --build

echo "[deploy] état :"
docker compose -f compose.prod.yml ps
