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

# Vérification de construction : échoue TÔT (au build) si le socle est
# anormal. On ouvre aussi les permissions de l'arborescence Java : certains
# miroirs locaux livrent des images aux droits restreints (root uniquement),
# ce qui casse l'exécution en tant qu'utilisateur non privilégié (exit 126).
RUN java -version \
    && chmod -R a+rX "${JAVA_HOME}" 2>/dev/null \
    || { echo "ERREUR : arborescence Java introuvable ou inutilisable (JAVA_HOME=${JAVA_HOME})"; exit 1; }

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
# Résolution du java à l'exécution : PATH d'abord, JAVA_HOME en secours.
ENTRYPOINT ["/bin/sh", "-c", "JAVA=$(command -v java || echo \"${JAVA_HOME:-}/bin/java\"); exec \"$JAVA\" -XX:MaxRAMPercentage=75 -jar app.jar"]
