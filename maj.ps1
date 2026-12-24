# maj.ps1 — mise à jour du poste Windows après un push
# Usage : powershell -ExecutionPolicy Bypass -File maj.ps1
# Ce que fait ce script :
#   1. git pull (le code est déjà vérifié par la CI côté GitHub)
#   2. reconstruction + redémarrage du backend dans le conteneur de dev
#   3. reconstruction du jar desktop (si Maven est présent sur Windows ;
#      sinon : IntelliJ → Maven → mirage-desktop → Lifecycle → package)
$ErrorActionPreference = 'Stop'
Set-Location 'C:\Users\julian\Documents\mirage-etl'

Write-Host '[maj] 1/3 — git pull…'
git pull --ff-only

Write-Host '[maj] 2/3 — backend (conteneur dev) : reconstruction et redémarrage…'
docker compose -f compose.dev.yml exec -d dev sh -c 'cd /workspace && (mvn -q -pl mirage-server -am install -DskipTests && mvn -q -pl mirage-server spring-boot:run) > /tmp/mirage-server.log 2>&1'

Write-Host '[maj] 3/3 — application desktop…'
if (Get-Command mvn -ErrorAction SilentlyContinue) {
    mvn -q -pl mirage-desktop -am package -DskipTests
} else {
    Write-Host '      Maven absent sur Windows : dans IntelliJ, Maven → mirage-desktop → Lifecycle → package'
}

Write-Host '[maj] terminée. Lancement de l''application :'
Write-Host '      java -jar mirage-desktop\target\mirage-desktop-0.1.0-SNAPSHOT.jar'
Write-Host 'Vérification du backend : curl http://localhost:8085/api/health'
