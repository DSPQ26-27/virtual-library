# syntax=docker/dockerfile:1
# Imagen de un módulo Spring Boot del backend (contexto: carpeta backend/).
#   docker build -f backend/Dockerfile --build-arg MODULO=usuarios-service backend
# MODULO: usuarios-service | catalogo-service | prestamos-service | importacion-service | gateway. "-am" compila también comun-seguridad.

FROM eclipse-temurin:21-jdk AS compilacion
ARG MODULO
WORKDIR /src
COPY . .
# Los servicios comparten Maven: solo uno puede instalar el wrapper/actualizar la cache a la vez.
# El id propio evita reutilizar una cache anterior que haya quedado incompleta por la carrera.
RUN --mount=type=cache,id=biblioteca-maven,target=/root/.m2,sharing=locked \
    sed -i 's/\r$//' mvnw && chmod +x mvnw && \
    ./mvnw -B -q -pl "${MODULO}" -am package -DskipTests -Djacoco.skip=true && \
    cp "${MODULO}/target/${MODULO}-0.0.1-SNAPSHOT.jar" /app.jar

FROM eclipse-temurin:21-jre
RUN groupadd --system app && useradd --system --gid app app
WORKDIR /app
COPY --from=compilacion /app.jar app.jar
USER app
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
ENV PUERTO_SALUD=8080
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=10 \
    CMD curl -fsS "http://localhost:${PUERTO_SALUD}/actuator/health" || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
