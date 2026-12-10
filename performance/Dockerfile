FROM eclipse-temurin:21-jre
# JAR: prestamos-service-0.0.1-SNAPSHOT.jar, usuarios-service-0.0.1-SNAPSHOT.jar, catalogo-service-0.0.1-SNAPSHOT.jar, importacion-service-0.0.1-SNAPSHOT.jar o gateway-0.0.1-SNAPSHOT.jar
ARG JAR=prestamos-service-0.0.1-SNAPSHOT.jar
WORKDIR /app
COPY ${JAR} app.jar
USER 10001:10001
ENV PUERTO_SALUD=8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=10 \
    CMD curl -fsS "http://localhost:${PUERTO_SALUD}/actuator/health" || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
