# ---------------------------------------------------------------------------
# MIRAGE Server — image de production
# Multi-étage. L'étage d'exécution reprend le SOCLE MAVEN (le même java qui
# a compilé) : aucune dépendance à la disposition interne des images
# eclipse-temurin locales (certains démons en ont des copies atypiques).
# Le client Slurm (squeue/sacct/sbatch) est embarqué ; l'authentification
# munge et la configuration du cluster sont montées au démarrage.
# ---------------------------------------------------------------------------

# Étape 1 : construction du backend (mirage-common + mirage-server)
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

# POM d'abord : couche de dépendances mise en cache par Docker
COPY pom.xml .
COPY mirage-common/pom.xml mirage-common/pom.xml
COPY mirage-server/pom.xml mirage-server/pom.xml
COPY mirage-desktop/pom.xml mirage-desktop/pom.xml
RUN mvn -q -pl mirage-server -am dependency:go-offline || true

# Sources du backend uniquement (le desktop n'est pas embarqué)
COPY mirage-common/src mirage-common/src
COPY mirage-server/src mirage-server/src
RUN mvn -q -pl mirage-server -am package -DskipTests

# Étape 2 : exécution — même socle que le build : java garanti présent
FROM maven:3.9-eclipse-temurin-21

# Résolution du java AU BUILD (l'étape de build l'a déjà utilisé avec
# succès) : le chemin absolu est figé dans un script d'entrée statique.
# Le conteneur ne cherche plus rien à l'exécution (certains miroirs livrent
# des socles sans PATH ni JAVA_HOME corrects). Les permissions de
# l'arborescence Java sont ouvertes pour l'exécution non privilégiée.
RUN JAVA_BIN="$(command -v java || echo "${JAVA_HOME:-}/bin/java")" \
    && if [ ! -x "$JAVA_BIN" ]; then JAVA_BIN="$(find / -name java -type f -executable 2>/dev/null | head -1)"; fi \
    && if [ -z "$JAVA_BIN" ] || [ ! -x "$JAVA_BIN" ]; then echo "ERREUR : java introuvable dans le socle"; exit 1; fi \
    && echo "java résolu : $JAVA_BIN" \
    && chmod -R a+rX "$(dirname "$(dirname "$JAVA_BIN")")" 2>/dev/null || true \
    && printf '#!/bin/sh\nexec "%s" -XX:MaxRAMPercentage=75 -jar /app/app.jar\n' "$JAVA_BIN" > /usr/local/bin/mirage-entry \
    && chmod 755 /usr/local/bin/mirage-entry

# Client Slurm pour le suivi squeue/sacct (sans lui, seul le suivi par
# fichiers fonctionne) ; non bloquant si le paquet est indisponible.
RUN apt-get update \
    && (apt-get install -y --no-install-recommends slurm-client \
        || echo "ATTENTION: slurm-client indisponible — squeue/sacct seront indisponibles") \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --create-home --uid 10001 mirage

WORKDIR /app
COPY --from=build /workspace/mirage-server/target/mirage-server-*.jar app.jar

USER mirage
EXPOSE 8085
ENTRYPOINT ["/usr/local/bin/mirage-entry"]
