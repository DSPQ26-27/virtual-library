package com.biblioteca.importacion.postgres;

import com.biblioteca.importacion.ImportacionApplication;
import com.biblioteca.importacion.ImportacionService;
import com.biblioteca.importacion.ModoImportacion;
import com.biblioteca.importacion.catalogo.CatalogoFalso;
import com.biblioteca.importacion.csv.ZipDePrueba;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.*;

/** Importación con PostgreSQL 17 real (Testcontainers): Flyway en el esquema "importacion" y una importación completa. */
@SpringBootTest(classes = ImportacionApplication.class, properties = {
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/no_conectar",
    "spring.datasource.username=no_conectar",
    "spring.datasource.password=no_conectar",
    "seguridad.jwt.secret=secreto-jwt-de-pruebas-solo-para-tests-0123456789",
    "seguridad.interno.token=token-interno-de-pruebas",
    "servicios.catalogo.url=http://localhost:1",
    "importacion.en-segundo-plano=false",
    "importacion.tamano-lote=1000",
    "importacion.libros-esperados=1500",
    "importacion.archivo=target/no-existe.zip"
})
@Import(ImportacionPostgresIT.Contenedor.class)
class ImportacionPostgresIT {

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
    @Autowired ImportacionService servicio;
    @Autowired CatalogoFalso catalogo;

    @Test
    void flywayCreaLaTablaEnElEsquemaImportacionYUnaImportacionSeGuarda() throws Exception {
        assertEquals(List.of("flyway_schema_history", "importaciones"), jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'importacion' ORDER BY 1", String.class));

        Path carpeta = Files.createTempDirectory("importacion-it");
        ReflectionTestUtils.setField(servicio, "archivo", ZipDePrueba.conLibros(1500).escribir(carpeta).toString());
        catalogo.reiniciar();
        var resultado = servicio.lanzar(ModoImportacion.MANUAL, 42L);

        assertEquals("COMPLETADA", resultado.estado().name());
        assertEquals(List.of(1000, 500), catalogo.lotes());
        assertEquals(1500, jdbc.queryForObject(
            "SELECT filas_procesadas FROM importacion.importaciones WHERE id = ?", Integer.class, resultado.id()));
        assertEquals(42L, jdbc.queryForObject(
            "SELECT solicitada_por FROM importacion.importaciones WHERE id = ?", Long.class, resultado.id()));
    }
}
