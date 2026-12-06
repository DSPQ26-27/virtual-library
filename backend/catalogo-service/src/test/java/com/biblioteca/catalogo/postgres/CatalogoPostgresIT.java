package com.biblioteca.catalogo.postgres;

import com.biblioteca.catalogo.CatalogoApplication;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Catálogo con PostgreSQL 17 real (Testcontainers): Flyway crea las tablas en el esquema "catalogo"
 * (historial incluido), los índices de trigramas usan pg_trgm de public, el perfil dev carga el catálogo
 * de ejemplo y la búsqueda y la réplica del outbox funcionan contra la base real.
 */
@SpringBootTest(classes = CatalogoApplication.class, properties = {
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/no_conectar",
    "spring.datasource.username=no_conectar",
    "spring.datasource.password=no_conectar",
    "seguridad.jwt.secret=secreto-jwt-de-pruebas-solo-para-tests-0123456789",
    "seguridad.interno.token=token-interno-de-pruebas",
    // Como currentSchema=catalogo,public de la URL real (la del contenedor no lo lleva): SQL sin calificar
    "spring.datasource.hikari.connection-init-sql=SET search_path TO catalogo, public",
    "spring.flyway.locations=classpath:db/migration,classpath:db/vendor/{vendor},classpath:db/seed"
})
@AutoConfigureMockMvc
@Import(CatalogoPostgresIT.Contenedor.class)
class CatalogoPostgresIT {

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
    void flywayUsaElEsquemaCatalogoConIndicesDeTrigramasYDatosDeEjemplo() {
        List<String> tablas = jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'catalogo' ORDER BY 1", String.class);
        assertEquals(List.of("ejemplares", "flyway_schema_history", "libro_materias", "libros", "materias"), tablas);
        assertEquals(0, jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'", Integer.class));
        assertEquals(3, jdbc.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE schemaname = 'catalogo' AND indexname LIKE '%_trgm'", Integer.class));
        assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM catalogo.libros", Integer.class));
        assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM catalogo.ejemplares", Integer.class));
    }

    @Test
    void busquedaYVistaDisponiblesSiguenLaReplicaDelOutbox() throws Exception {
        mvc.perform(get("/api/libros").param("q", "quijote").param("vista", "DISPONIBLES")
                .with(user("lector").roles("STUDENT")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].disponible").value(true));

        // El outbox de Préstamos avisa de que las dos copias del Quijote están prestadas
        mvc.perform(put("/internal/ejemplares/estado").header("X-Internal-Token", "token-interno-de-pruebas")
                .contentType(MediaType.APPLICATION_JSON)
                .content("[{\"ejemplarId\":1,\"estado\":\"PRESTADO\",\"version\":1},"
                    + "{\"ejemplarId\":2,\"estado\":\"PRESTADO\",\"version\":1}]"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.aplicados").value(2));

        mvc.perform(get("/api/libros").param("q", "quijote").param("vista", "DISPONIBLES")
                .with(user("lector").roles("STUDENT")))
            .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/libros").param("q", "quijote").param("vista", "BIBLIOTECA")
                .with(user("lector").roles("STUDENT")))
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].disponible").value(false));
    }

    @Test
    void loteDeImportacionIdempotenteContraPostgresql() throws Exception {
        // El ISBN con guiones del Quijote de ejemplo coincide con el del lote sin guiones: no se duplica
        String quijote = "{\"isbn\":\"9788437604947\",\"titulo\":\"Don Quijote (OL)\",\"autor\":\"Cervantes\","
            + "\"openlibraryKey\":\"/books/OLPG1M\",\"materias\":[\"Novela PG\"]}";
        String nuevo = "{\"isbn\":\"9990000000999\",\"titulo\":\"Nuevo PG\",\"autor\":\"Autora\","
            + "\"anioPublicacion\":2020,\"openlibraryKey\":\"/books/OLPG2M\",\"materias\":[\"Novela PG\"]}";
        String cuerpo = "{\"libros\":[" + quijote + "," + nuevo + "]}";
        try {
            for (int vez = 0; vez < 2; vez++) {
                mvc.perform(post("/internal/importacion/lotes").header("X-Internal-Token", "token-interno-de-pruebas")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.insertados").value(vez == 0 ? 1 : 0))
                    .andExpect(jsonPath("$.existentes").value(vez == 0 ? 1 : 2))
                    .andExpect(jsonPath("$.relacionesNuevas").value(vez == 0 ? 2 : 0));
            }
            assertEquals(5, jdbc.queryForObject("SELECT count(*) FROM catalogo.libros", Integer.class));
            assertEquals("Don Quijote de la Mancha", jdbc.queryForObject(
                "SELECT titulo FROM catalogo.libros WHERE isbn = '978-84-376-0494-7'", String.class));
        } finally {
            jdbc.update("DELETE FROM catalogo.libro_materias WHERE materia_id IN "
                + "(SELECT id FROM catalogo.materias WHERE nombre = 'Novela PG')");
            jdbc.update("DELETE FROM catalogo.materias WHERE nombre = 'Novela PG'");
            jdbc.update("DELETE FROM catalogo.libros WHERE openlibrary_key = '/books/OLPG2M'");
        }
    }
}
