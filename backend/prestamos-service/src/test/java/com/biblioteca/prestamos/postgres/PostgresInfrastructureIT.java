package com.biblioteca.prestamos.postgres;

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
        // Historial propio y consolidado en el esquema "prestamos" (#106): V1 tablas, V2 índice parcial,
        // V3/V4 configuración (US18), V5 avisos internos (US15).
        assertEquals(List.of("1", "2", "3", "4", "5"), jdbc.queryForList(
            "SELECT version FROM prestamos.flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank", String.class));
        assertEquals("prestamos", jdbc.queryForObject("SELECT current_schema()", String.class));
    }

    @Test
    void elEsquemaSoloTieneLasTablasDelServicio() {
        assertEquals(List.of("avisos", "configuracion_prestamos", "coordinacion_prestamos", "ejemplares_circulacion",
                "flyway_schema_history", "outbox_ejemplares", "prestamos", "solicitudes_espera"),
            jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables WHERE table_schema = 'prestamos' ORDER BY table_name
                """, String.class));
        // Nada en public: ni copias de libros, ejemplares o usuarios de otros servicios.
        assertEquals(0, jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'", Integer.class));
    }

    @Test
    void indiceParcialYBloqueoDeCoordinacion() {
        String indice = jdbc.queryForObject("""
            SELECT indexdef FROM pg_indexes WHERE schemaname = 'prestamos'
              AND indexname = 'uq_prestamos_ejemplar_activo'
            """, String.class);
        assertNotNull(indice);
        assertTrue(indice.contains("UNIQUE INDEX"));
        assertTrue(indice.contains("ejemplar_id"));
        assertTrue(indice.contains("WHERE") && indice.contains("ACTIVO"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM coordinacion_prestamos WHERE id = 1", Integer.class));
    }

    @Test
    void lasClavesForaneasSoloRelacionanTablasLocales() {
        // Usuarios y Catálogo son otros servicios: usuario_id, libro_id y ejemplar_id no tienen FK hacia ellos.
        assertEquals(List.of("fk_avisos_prestamo", "fk_prestamos_circulacion"), jdbc.queryForList("""
            SELECT c.conname FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace
            WHERE c.contype = 'f' AND n.nspname = 'prestamos' ORDER BY c.conname
            """, String.class));
    }
}
