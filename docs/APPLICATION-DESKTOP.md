# MIRAGE Desktop — application Swing (lot 05)

Application Windows autonome, esthétique logicielle des années 2000 :
menus traditionnels, arborescence, tableaux, onglets et console
d'exécution. Elle constitue le point d'entrée interactif pour exploiter les
campagnes du cluster, via le backend `mirage-server` (image Docker exécutée
sur le master).

## Construction et lancement

```bash
mvn -pl mirage-desktop package          # jar autonome (dépendances incluses)
java -jar mirage-desktop/target/mirage-desktop-0.1.0-SNAPSHOT.jar
```

L'installateur Windows (`.exe` / `.msi`) viendra au lot 10 avec `jpackage`.

## Fonctionnalités

| Menu / zone | Fonction |
|---|---|
| Campagne → Sélectionner par Job ID… | choix d'une campagne (liste découverte + saisie libre) |
| Campagne → Actualiser la liste | relance la découverte sur le cluster |
| Campagne → Recharger (Ctrl+R) | relit la campagne courante |
| Campagne → Lancer l'ETL complet (Ctrl+E) | extraction → validation → consolidation → ClickHouse → PostgreSQL |
| Arborescence (gauche) | exploration récursive, tailles, tri dossiers/fichiers |
| Onglet Métadonnées | configuration (metadata.json) + exécution des étapes |
| Onglet Résultats | union « found gagne » + détail par worker |
| Onglet Qualité | contrôles d'intégrité/cohérence (échecs en tête) |
| Onglet Analyse | statistiques scientifiques (Hipparchus) + comparaison intercampagnes |
| Onglet Fichier | consultation des CSV, JSON, logs (aperçu borné) |
| Onglet Console | journal horodaté de toutes les opérations |
| Outils → Connexion… | URL du backend + paramètres du tunnel SSH (API + Grafana) |
| Outils → Relancer le tunnel SSH | réouverture manuelle du tunnel |
| Bouton Grafana | ouvre les dashboards dans le navigateur (port local du tunnel) |
| Barre d'état | campagne courante, état du tunnel, opération en cours |

## Tunnel SSH automatique

Au démarrage, si le tunnel est activé (`~/.mirage/desktop.properties`),
l'application lance le client OpenSSH du système
(`C:\Windows\System32\OpenSSH\ssh.exe` sur Windows 10/11) :

```
ssh -N -L 8085:localhost:8085 -p 22 julian@master.mirage.local
    -i <clé> -o ExitOnForwardFailure=yes -o ServerAliveInterval=30
```

Le processus est surveillé (la console trace l'ouverture, la sortie et la
fermeture du tunnel) et peut être relancé depuis le menu Outils. Le backend
est ensuite atteint sur le port local redirigé (`http://localhost:8085`).

## Structure

```
mirage-desktop/src/main/java/fr/mirage/desktop/
├── MirageDesktopApp.java        # point d'entrée (L&F, configuration, console)
├── api/ApiClient.java           # client HTTP du backend (JsonNode, tolérant)
├── api/ApiException.java
├── ssh/SshTunnelService.java    # processus OpenSSH surveillé
├── ssh/ConnectionSettings.java  # ~/.mirage/desktop.properties
└── ui/                          # MainFrame, TreePanel, MetadataPanel,
                                 # ResultsPanel, QualityPanel, FilePreviewPanel,
                                 # ConsolePanel, StatusBar, dialogues
```

Tests : `ApiClientTest` (serveur HTTP embarqué, formes JSON réelles de l'API)
et `ConnectionSettingsTest` (persistance).
