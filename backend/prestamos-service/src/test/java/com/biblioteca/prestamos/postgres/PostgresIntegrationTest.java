package com.biblioteca.prestamos.postgres;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/no_conectar",
    "spring.datasource.username=no_conectar",
    "spring.datasource.password=no_conectar",
    "spring.datasource.driver-class-name=org.postgresql.Driver",
    "spring.flyway.url=jdbc:postgresql://127.0.0.1:1/no_conectar",
    "spring.flyway.user=no_conectar",
    "spring.flyway.password=no_conectar",
    "spring.jpa.hibernate.ddl-auto=validate",
    "outbox.publicacion-automatica=false",
    "avisos.vencimientos-automaticos=false",
    // La URL de Testcontainers no lleva currentSchema: las consultas sin calificar van al esquema propio.
    "spring.datasource.hikari.connection-init-sql=SET search_path TO prestamos, public",
    "seguridad.jwt.secret=secreto-jwt-de-pruebas-solo-para-tests-0123456789"
})
@Import(PostgresTestConfiguration.class)
public @interface PostgresIntegrationTest {}
