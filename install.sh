#!/bin/bash
# ---------------------------------------------------------------------------
# MIRAGE — installation complète sur le master du cluster (idempotente)
# Usage : ./install.sh   (depuis le clone du dépôt, n'importe où)
# Ce que fait ce script :
#   0. prérequis Docker (diagnostic précis : groupe manquant / démon arrêté)
#   1. met le code à jour (git reset --hard origin/main : les scripts du
#      dépôt sont canoniques ; le .env local, non versionné, est préservé)
#   2. crée .env une seule fois (mot de passe PostgreSQL généré automatiquement)
#   3. crée le chemin canonique /srv/cluster/mirage (lien symbolique) si le
#      clone est ailleurs — Slurm doit voir les scripts au même chemin que
#      le conteneur
#   4. vérifie les binaires (rtgen/rtsort/rcrack/rtdump à copier une fois)
#   5. déploie la pile (deploy.sh) et teste la santé du backend
# ---------------------------------------------------------------------------
set -euo pipefail
cd "$(dirname "$0")"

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
    echo "  À adapter ensuite si besoin (nano .env) : chemins, partition…"
else
    echo "  .env déjà présent, conservé tel quel."
fi

echo "[install] 3/5 — chemin canonique /srv/cluster/mirage…"
CANONICAL=/srv/cluster/mirage
if [ "$(pwd -P)" = "$CANONICAL" ]; then
    echo "  le clone est déjà au chemin canonique."
elif [ -e "$CANONICAL" ]; then
    echo "  $CANONICAL existe déjà — vérifiez qu'il pointe ce clone : $(readlink -f "$CANONICAL" 2>/dev/null || echo "$CANONICAL")"
else
    sudo mkdir -p "$(dirname "$CANONICAL")"
    sudo ln -s "$(pwd -P)" "$CANONICAL"
    echo "  lien créé : $CANONICAL → $(pwd -P)"
    echo "  (indispensable : Slurm, côté hôte, doit voir les scripts au même chemin que le conteneur)"
fi

echo "[install] 4/5 — binaires du moteur…"
mkdir -p bin
for tool in rtgen rtsort rcrack rtdump; do
    if [ ! -x "bin/$tool" ]; then
        echo "  ATTENTION : bin/$tool absent — copiez les binaires dans $PWD/bin (une seule fois)"
    fi
done

echo "[install] 5/5 — déploiement de la pile…"
bash ./deploy.sh

echo "[install] santé du backend…"
sleep 3
curl -s http://localhost:8085/api/health && echo || echo "  (backend encore en démarrage — réessayez : curl http://localhost:8085/api/health)"

echo
echo "[install] terminé. Depuis le poste Windows : Tunnel SSH… vers ce master, et tout est prêt."
