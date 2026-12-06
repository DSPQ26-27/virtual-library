package com.biblioteca.backend.postgres;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.*;

@PostgresIntegrationTest
class PostgresInfrastructureIT {
    @Autowired PostgreSQLContainer postgres;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired Flyway flyway;
    @Autowired EntityManagerFactory entityManagerFactory;

    @Test
    void springUsaElContenedorPostgresql17ConEsquemaValidado() throws Exception {
        assertTrue(postgres.isRunning());
        try (Connection conexion = dataSource.getConnection()) {
            assertEquals("PostgreSQL", conexion.getMetaData().getDatabaseProductName());
            assertEquals(17, conexion.getMetaData().getDatabaseMajorVersion());
            assertEquals(postgres.getJdbcUrl(), conexion.getMetaData().getURL());
            assertEquals(postgres.getDatabaseName(), conexion.getCatalog());
            assertEquals(postgres.getUsername(), conexion.getMetaData().getUserName());
        }
        assertTrue(entityManagerFactory.isOpen());
        assertEquals(0, flyway.info().pending().length);
        assertTrue(flyway.validateWithResult().validationSuccessful);
        assertEquals(16, jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class));
        assertEquals(List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16"),
            jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class));
    }

    @Test
    void migracionesEspecificasCreanExtensionIndicesYCoordinacion() {
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM pg_extension WHERE extname = 'pg_trgm'", Integer.class));
        assertEquals(6, jdbc.queryForObject("""
            SELECT count(*) FROM pg_indexes WHERE schemaname = current_schema() AND indexname IN
            ('idx_libros_titulo_trgm', 'idx_libros_autor_trgm', 'idx_libros_isbn_trgm',
             'idx_libros_categoria_lower', 'idx_libros_titulo_id', 'idx_ejemplares_libro_activo_estado')
            """, Integer.class));
        String indice = jdbc.queryForObject("""
            SELECT indexdef FROM pg_indexes WHERE schemaname = current_schema()
              AND indexname = 'uq_prestamos_ejemplar_activo'
            """, String.class);
        assertNotNull(indice);
        assertTrue(indice.contains("UNIQUE INDEX"));
        assertTrue(indice.contains("ejemplar_id"));
        assertTrue(indice.contains("WHERE") && indice.contains("ACTIVO"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM coordinacion_prestamos WHERE id = 1", Integer.class));
    }

    @Test
    void v14QuitaLasClavesForaneasHaciaUsuariosPeroConservaLaTabla() {
        // Usuarios es ahora otro servicio: usuario_id queda como referencia sin FK (#101).
        assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM pg_constraint
            WHERE contype = 'f' AND confrelid = 'usuarios'::regclass
            """, Integer.class));
        assertEquals(List.of("fk_prestamos_circulacion"), jdbc.queryForList("""
            SELECT conname FROM pg_constraint WHERE contype = 'f'
              AND conrelid IN ('prestamos'::regclass, 'solicitudes_espera'::regclass)
            ORDER BY conname
            """, String.class));
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.tables WHERE table_schema = current_schema() AND table_name = 'usuarios'",
            Integer.class));
    }

    @Test
    void v16DesacoplaElCatalogoSinBorrarSusTablas() {
        // Catálogo es ahora otro servicio: ninguna FK de circulación apunta a libros ni ejemplares (#102).
        assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM pg_constraint
            WHERE contype = 'f' AND confrelid IN ('libros'::regclass, 'ejemplares'::regclass)
              AND conrelid NOT IN ('ejemplares'::regclass, 'libro_materias'::regclass)
            """, Integer.class));
        // Las tablas antiguas se conservan (con comentario) hasta migrar los datos a catalogo.
        for (String tabla : List.of("libros", "ejemplares", "materias", "libro_materias")) {
            String comentario = jdbc.queryForObject("SELECT obj_description(?::regclass, 'pg_class')", String.class, tabla);
            assertNotNull(comentario, tabla);
            assertTrue(comentario.contains("V16"), comentario);
        }
        // El código de cada copia pasa a circulación (lo muestran los préstamos)
        assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM ejemplares_circulacion c JOIN ejemplares e ON e.id = c.ejemplar_id
            WHERE c.codigo IS DISTINCT FROM e.codigo
            """, Integer.class));
    }
}
