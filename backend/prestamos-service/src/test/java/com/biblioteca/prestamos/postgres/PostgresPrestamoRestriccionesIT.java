package com.biblioteca.prestamos.postgres;

import com.biblioteca.prestamos.prestamo.EjemplarCirculacion;
import com.biblioteca.prestamos.prestamo.EjemplarCirculacionRepository;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.prestamo.Prestamo;
import com.biblioteca.prestamos.prestamo.PrestamoRepository;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import jakarta.persistence.EntityManager;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

@PostgresIntegrationTest
class PostgresPrestamoRestriccionesIT {
    @Autowired PostgreSQLContainer postgres;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Autowired UsuariosFalsos usuarios;
    @Autowired CirculacionDePrueba datosPrueba;
    @Autowired EjemplarCirculacionRepository copias;
    @Autowired PrestamoRepository prestamos;
    @Autowired EntityManager entityManager;

    private record Datos(long usuario, long libro, long ejemplar, long prestamo) {}
    private Datos datos;

    @BeforeEach
    void crearDatosConfirmados() throws Exception {
        comprobarConexionAislada();
        datos = new TransactionTemplate(manager).execute(status -> {
            String clave = UUID.randomUUID().toString();
            EstadoUsuario usuario = usuarios.estudiante();
            long libro = datosPrueba.libro("Libro de prueba").id();
            long ejemplar = datosPrueba.copia(libro, clave);
            Prestamo prestamo = prestamos.saveAndFlush(new Prestamo(copias.findById(ejemplar).orElseThrow(), usuario.id()));
            return new Datos(usuario.id(), libro, ejemplar, prestamo.getId());
        });
    }

    @AfterEach
    void limpiarDatosPropios() throws Exception {
        if (datos == null) return;
        comprobarConexionAislada();
        new TransactionTemplate(manager).executeWithoutResult(status -> datosPrueba.borrar(datos.libro()));
    }

    private void comprobarConexionAislada() throws Exception {
        assertTrue(postgres.isRunning());
        try (var conexion = dataSource.getConnection()) {
            assertEquals(postgres.getJdbcUrl(), conexion.getMetaData().getURL());
            assertEquals(postgres.getDatabaseName(), conexion.getCatalog());
            assertEquals(postgres.getUsername(), conexion.getMetaData().getUserName());
        }
    }

    // Traslada la comprobación SQL que antes se omitía con H2 a la suite PostgreSQL.
    @Test
    void postgresImpideDosPrestamosActivosDelMismoEjemplar() {
        assertEquals(1, contar("ACTIVO"));
        DataIntegrityViolationException error = assertThrows(DataIntegrityViolationException.class,
            () -> new TransactionTemplate(manager).executeWithoutResult(status -> jdbc.update("""
                INSERT INTO prestamos (ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, estado)
                SELECT ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, estado
                FROM prestamos WHERE id = ?
                """, datos.prestamo())));
        comprobarViolacionV10(error);
        assertEquals(1, contar("ACTIVO"));
        assertEquals(1, total());
    }

    @Test
    void jpaNoPuedeInsertarOtroActivoNiDejarCambiosTrasElFallo() {
        RuntimeException error = assertThrows(RuntimeException.class,
            () -> new TransactionTemplate(manager).executeWithoutResult(status -> {
                EjemplarCirculacion ejemplar = entityManager.getReference(EjemplarCirculacion.class, datos.ejemplar());
                prestamos.saveAndFlush(new Prestamo(ejemplar, datos.usuario()));
            }));
        comprobarViolacionV10(error);
        assertEquals(1, contar("ACTIVO"));
        assertEquals(1, total());
    }

    @Test
    void flushDeDevolucionPermiteNuevoPrestamoYConservaHistorial() {
        Long nuevoId = new TransactionTemplate(manager).execute(status -> {
            Prestamo anterior = prestamos.findById(datos.prestamo()).orElseThrow();
            anterior.devolver();
            prestamos.flush();
            return prestamos.saveAndFlush(new Prestamo(anterior.getEjemplar(), anterior.getUsuarioId())).getId();
        });
        assertNotNull(nuevoId);
        assertNotEquals(datos.prestamo(), nuevoId);
        assertEquals(1, contar("ACTIVO"));
        assertEquals(1, contar("DEVUELTO"));
        assertEquals(2, total());
        assertEquals(1, jdbc.queryForObject("""
            SELECT count(*) FROM prestamos WHERE id = ? AND ejemplar_id = ?
              AND estado = 'DEVUELTO' AND fecha_devolucion IS NOT NULL
            """, Integer.class, datos.prestamo(), datos.ejemplar()));
    }

    private int contar(String estado) {
        return jdbc.queryForObject("SELECT count(*) FROM prestamos WHERE ejemplar_id = ? AND estado = ?",
            Integer.class, datos.ejemplar(), estado);
    }

    private int total() {
        return jdbc.queryForObject("SELECT count(*) FROM prestamos WHERE ejemplar_id = ?", Integer.class, datos.ejemplar());
    }

    private void comprobarViolacionV10(Throwable error) {
        Throwable causa = error;
        while (causa != null && !(causa instanceof SQLException)) causa = causa.getCause();
        assertInstanceOf(SQLException.class, causa);
        SQLException sql = (SQLException) causa;
        assertEquals("23505", sql.getSQLState());
        assertTrue(sql.getMessage().contains("uq_prestamos_ejemplar_activo"));
    }
}
