package com.biblioteca.usuarios.postgres;

import com.biblioteca.usuarios.UsuariosApplication;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Usuarios con PostgreSQL 17 real (Testcontainers): Flyway crea la tabla en el esquema "usuarios"
 * con su historial dentro de ese esquema, el perfil dev carga los usuarios de prueba y el registro
 * y el login funcionan contra la base real.
 */
@SpringBootTest(classes = UsuariosApplication.class, properties = {
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/no_conectar",
    "spring.datasource.username=no_conectar",
    "spring.datasource.password=no_conectar",
    "seguridad.jwt.secret=secreto-jwt-de-pruebas-solo-para-tests-0123456789",
    "seguridad.interno.token=token-interno-de-pruebas",
    "spring.flyway.locations=classpath:db/migration,classpath:db/seed"
})
@AutoConfigureMockMvc
@Import(UsuariosPostgresIT.Contenedor.class)
class UsuariosPostgresIT {

    @TestConfiguration(proxyBeanMethods = false)
    static class Contenedor {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer(DockerImageName.parse("postgres:17.11"))
                .withDatabaseName("biblioteca").withUsername("biblioteca_test").withPassword("biblioteca_test");
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    @Test
    void flywayUsaElEsquemaUsuariosYCargaLosUsuariosDePrueba() {
        List<String> tablas = jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'usuarios' ORDER BY 1",
            String.class);
        assertEquals(List.of("flyway_schema_history", "usuarios"), tablas);
        assertEquals(0, jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'", Integer.class));
        assertEquals(5, jdbc.queryForObject("SELECT count(*) FROM usuarios.usuarios WHERE email LIKE '%@biblioteca.local'",
            Integer.class));
    }

    @Test
    void registroLoginYEstadoInternoContraPostgres() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Pg Prueba\",\"email\":\"pg-" + System.nanoTime() + "@example.com\",\"password\":\"ClavePrueba123\"}"))
            .andExpect(status().isCreated());
        long id = jdbc.queryForObject("SELECT id FROM usuarios.usuarios WHERE email = 'estudiante1@biblioteca.local'",
            Long.class);
        mvc.perform(get("/internal/usuarios/{id}/estado", id).header("X-Internal-Token", "token-interno-de-pruebas"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rol").value("STUDENT"))
            .andExpect(jsonPath("$.activo").value(true));
    }
}
