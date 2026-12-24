#!/bin/bash
# ---------------------------------------------------------------------------
# MIRAGE — installation complète sur le master du cluster (idempotente)
# Usage : ./install.sh   (depuis le clone du dépôt, n'importe où)
#
# AUCUN chemin n'est imposé : tout se règle dans .env (chemins réels de
# votre cluster). Le compose monte chaque dossier au même chemin dans le
# conteneur, donc Slurm (hôte) et le backend (conteneur) voient les mêmes
# fichiers, quel que soit l'endroit que vous choisissez.
#
# Ce que fait ce script :
#   0. prérequis Docker (diagnostic précis : groupe manquant / démon arrêté)
#   1. met le code à jour (git reset --hard origin/main : les scripts du
#      dépôt sont canoniques ; le .env local, non versionné, est préservé)
#   2. crée .env une seule fois (mot de passe PostgreSQL généré automatiquement)
#   3. vérifie que les chemins du .env existent et que les binaires sont là
#   4. déploie la pile (deploy.sh)
#   5. teste la santé du backend
# ---------------------------------------------------------------------------
set -euo pipefail
cd "$(dirname "$0")"

env_value() { # env_value FICHIER VARIABLE → valeur (sans le préfixe VARIABLE=)
    grep -E "^$2=" "$1" 2>/dev/null | head -1 | cut -d= -f2-
}

echo "[install] prérequis…"
command -v docker >/dev/null 2>&1 || { echo "ERREUR : docker absent sur ce poste" >&2; exit 1; }
if ! docker info >/dev/null 2>&1; then
    if docker info 2>&1 | grep -qi 'permission denied'; then
        echo "ERREUR : accès au démon Docker refusé pour l'utilisateur $USER." >&2
        echo "        Ajoutez-le au groupe docker puis reconnectez-vous :" >&2
        echo "          sudo usermod -aG docker $USER" >&2
        echo "          (fermer et rouvrir la session SSH, puis relancer ./install.sh)" >&2
    else
        echo "ERREUR : démon docker indisponible (démarrez-le : sudo systemctl start docker)" >&2
    fi
    exit 1
fi

echo "[install] 1/5 — mise à jour du dépôt…"
if git fetch --quiet origin 2>/dev/null; then
    git reset --hard --quiet origin/main
    echo "  code mis à jour (les scripts du dépôt sont canoniques ; .env local préservé)."
else
    echo "  dépôt distant injoignable — on continue avec le code local."
fi

echo "[install] 2/5 — configuration .env…"
if [ ! -f .env ]; then
    cp .env.example .env
    PASSWORD=$(openssl rand -hex 16 2>/dev/null || head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n')
    sed -i "s/^POSTGRES_PASSWORD=.*/POSTGRES_PASSWORD=$PASSWORD/" .env
    echo "  .env créé avec un mot de passe PostgreSQL généré automatiquement."
else
    echo "  .env déjà présent, conservé tel quel."
fi
# ClickHouse exige un mot de passe : généré s'il manque (y compris sur un
# .env existant — sans lui, le compte default est restreint à localhost).
if ! grep -qE '^CLICKHOUSE_PASSWORD=.+' .env; then
    CHPASS=$(openssl rand -hex 16 2>/dev/null || head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n')
    echo "CLICKHOUSE_PASSWORD=$CHPASS" >> .env
    echo "  CLICKHOUSE_PASSWORD généré et ajouté au .env."
fi
echo "  Les chemins se règlent DANS CE FICHIER (nano .env) : libre choix, ils"
echo "  doivent simplement exister sur ce poste (résultats, scripts, binaires)."

echo "[install] 3/5 — vérification des chemins et des binaires…"
for var in MIRAGE_RESULTS_ROOT MIRAGE_ORCHESTRATION_SCRIPTS_DIR MIRAGE_ORCHESTRATION_BIN_DIR; do
    path=$(env_value .env "$var")
    [ -n "$path" ] || continue
    if [ ! -d "$path" ]; then
        echo "  ATTENTION : $path ($var) n'existe pas sur ce poste — corrigez .env ou créez-le."
    else
        echo "  OK : $path ($var)"
    fi
done
BIN_DIR=$(env_value .env MIRAGE_ORCHESTRATION_BIN_DIR)
BIN_DIR=${BIN_DIR:-/srv/cluster/mirage/bin}
for tool in rtgen rtsort rcrack rtdump; do
    if [ ! -x "$BIN_DIR/$tool" ]; then
        echo "  ATTENTION : $BIN_DIR/$tool absent — copiez les binaires dans $BIN_DIR (une seule fois)"
    fi
done

echo "[install] 4/5 — déploiement de la pile…"
# l'espace de travail appartient à l'identité du conteneur (compte mirage)
UID_CTR=$(env_value .env MIRAGE_UID); UID_CTR=${UID_CTR:-1000}
GID_CTR=$(env_value .env MIRAGE_GID); GID_CTR=${GID_CTR:-1000}
mkdir -p workspace
sudo chown -R "$UID_CTR:$GID_CTR" workspace 2>/dev/null \
    || chown -R "$UID_CTR:$GID_CTR" workspace 2>/dev/null \
    || echo "  ATTENTION : impossible de donner workspace/ au conteneur ($UID_CTR:$GID_CTR)"
bash ./deploy.sh

echo "[install] 5/5 — santé du backend…"
sleep 3
curl -s http://localhost:8085/api/health && echo || echo "  (backend encore en démarrage — réessayez : curl http://localhost:8085/api/health)"

echo
echo "[install] terminé. Depuis le poste Windows : Tunnel SSH… vers ce master, et tout est prêt."
