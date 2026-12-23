# ---------------------------------------------------------------------------
# MIRAGE Server — image de production
# Multi-étage : construction Maven puis exécution sur JRE léger, non-root.
# Le client Slurm (squeue/sacct/sbatch) est embarqué pour le suivi en direct ;
# l'authentification munge et la configuration du cluster sont montées au
# démarrage (voir compose.prod.yml).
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

# Étape 2 : exécution
FROM eclipse-temurin:21-jre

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
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
