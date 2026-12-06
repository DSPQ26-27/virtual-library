FROM eclipse-temurin:21-jre
# JAR: prestamos-service-0.0.1-SNAPSHOT.jar, usuarios-service-0.0.1-SNAPSHOT.jar, catalogo-service-0.0.1-SNAPSHOT.jar o gateway-0.0.1-SNAPSHOT.jar
ARG JAR=prestamos-service-0.0.1-SNAPSHOT.jar
WORKDIR /app
COPY ${JAR} app.jar
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
