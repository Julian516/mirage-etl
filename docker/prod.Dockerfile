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

# Le JDK est COPIÉ au build vers /usr/lib/jvm/temurin-21, un emplacement
# qu'aucun montage de convenance ne peut masquer (leçon apprise : monter
# /opt masquait /opt/java et cassait le lancement). Le chemin absolu est
# figé dans un script d'entrée statique : aucune résolution à l'exécution.
RUN JAVA_BIN="$(command -v java || echo "${JAVA_HOME:-}/bin/java")" \
    && if [ ! -x "$JAVA_BIN" ]; then JAVA_BIN="$(find / -name java -type f -executable 2>/dev/null | head -1)"; fi \
    && if [ -z "$JAVA_BIN" ] || [ ! -x "$JAVA_BIN" ]; then echo "ERREUR : java introuvable dans le socle"; exit 1; fi \
    && echo "java résolu : $JAVA_BIN" \
    && mkdir -p /usr/lib/jvm \
    && cp -a "$(dirname "$(dirname "$JAVA_BIN")")" /usr/lib/jvm/temurin-21 \
    && chmod -R a+rX /usr/lib/jvm/temurin-21 \
    && printf '#!/bin/sh\nexec "/usr/lib/jvm/temurin-21/bin/java" -XX:MaxRAMPercentage=75 -jar /app/app.jar\n' > /usr/local/bin/mirage-entry \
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
