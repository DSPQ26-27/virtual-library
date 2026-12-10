package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.PrestamosApplication;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

/** Persistencia de préstamos en H2 con rollback: fechas, estado, historial y reglas de la tabla (Issue #57). */
@SpringBootTest(classes = PrestamosApplication.class)
@ActiveProfiles("test")
@Transactional
class PrestamoPersistenceIntegrationTests {

    private static final LocalDateTime INICIO = LocalDateTime.of(2026, 11, 17, 10, 0);

    @Autowired private PrestamoRepository prestamos;
    @Autowired private EjemplarCirculacionRepository copias;
    @Autowired private CirculacionDePrueba datos;
    @Autowired private UsuariosFalsos usuarios;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbc;

    private EstadoUsuario estudiante(String email) {
        return usuarios.estudiante();
    }

    /** Copia de la circulación de ejemplo (db/seed, perfil dev y pruebas): EJ-0001..EJ-0004. */
    private EjemplarCirculacion ejemplar(String codigo) {
        return copias.findById(datos.idCopia(codigo)).orElseThrow();
    }

    /** Guarda los cambios y vacía la caché de JPA para leer lo que de verdad hay en la base de datos. */
    private Prestamo releer(Prestamo prestamo) {
        entityManager.flush();
        entityManager.clear();
        return prestamos.findById(prestamo.getId()).orElseThrow();
    }

    private long contar(EstadoUsuario usuario, EstadoPrestamo estado) {
        return prestamos.countByUsuarioIdAndEstado(usuario.id(), estado);
    }

    /** Inserta con SQL directo, sin pasar por la clase Prestamo, para probar las reglas de la tabla. */
    private void insertar(long usuarioId, String estado, LocalDateTime vencimiento, LocalDateTime devolucion) {
        jdbc.update("""
            INSERT INTO prestamos (ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, fecha_devolucion, estado)
            VALUES (?, ?, ?, ?, ?, ?)
            """, ejemplar("EJ-0004").getEjemplarId(), usuarioId, INICIO, vencimiento, devolucion, estado);
    }

    // --- La clase Prestamo se guarda bien ---

    @Test
    void unPrestamoNuevoEstaActivoYVenceA30Dias() {
        Prestamo prestamo = prestamos.save(new Prestamo(ejemplar("EJ-0001"), estudiante("prestamo-nuevo@example.com").id()));

        Prestamo guardado = releer(prestamo);

        assertEquals(EstadoPrestamo.ACTIVO, guardado.getEstado());
        assertTrue(guardado.isActivo());
        assertNull(guardado.getFechaDevolucion());
        assertEquals(guardado.getFechaPrestamo().plusDays(30), guardado.getFechaVencimiento());
        assertEquals("EJ-0001", guardado.getEjemplar().getCodigo());
        assertNotNull(guardado.getUsuarioId());
    }

    @Test
    void devolverCierraElPrestamoYLoConservaEnElHistorial() {
        Prestamo prestamo = releer(prestamos.save(
            new Prestamo(ejemplar("EJ-0001"), estudiante("prestamo-devuelto@example.com").id())));
        long total = prestamos.count();

        prestamo.devolver();
        Prestamo devuelto = releer(prestamo);

        assertEquals(EstadoPrestamo.DEVUELTO, devuelto.getEstado());
        assertFalse(devuelto.isActivo());
        assertNotNull(devuelto.getFechaDevolucion());
        assertEquals(total, prestamos.count());

        LocalDateTime fechaDevolucion = devuelto.getFechaDevolucion();
        devuelto.devolver();
        assertEquals(fechaDevolucion, releer(devuelto).getFechaDevolucion());
    }

    @Test
    void consultaParaDevolucionSoloEncuentraElPrestamoDelPropietario() {
        EstadoUsuario propietario = estudiante("propietario-devolucion@example.com");
        EstadoUsuario otro = estudiante("otro-devolucion@example.com");
        Prestamo prestamo = prestamos.saveAndFlush(new Prestamo(ejemplar("EJ-0001"), propietario.id()));
        entityManager.clear();

        assertTrue(prestamos.findPropioParaActualizar(prestamo.getId(), otro.id()).isEmpty());
        Prestamo bloqueado = prestamos.findPropioParaActualizar(prestamo.getId(), propietario.id()).orElseThrow();
        assertEquals(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE, entityManager.getLockMode(bloqueado));
        bloqueado.devolver();
        assertEquals(EstadoPrestamo.DEVUELTO, releer(bloqueado).getEstado());
        assertTrue(prestamos.findPropioParaActualizar(-1L, propietario.id()).isEmpty());
    }

    @Test
    void cuentaLosPrestamosActivosDeCadaUsuario() {
        EstadoUsuario ana = estudiante("prestamo-ana@example.com");
        EstadoUsuario luis = estudiante("prestamo-luis@example.com");
        Prestamo anterior = prestamos.save(new Prestamo(ejemplar("EJ-0001"), ana.id()));
        anterior.devolver();
        prestamos.flush(); // PostgreSQL comprueba el índice único al insertar el siguiente préstamo.
        prestamos.save(new Prestamo(ejemplar("EJ-0001"), ana.id()));
        prestamos.save(new Prestamo(ejemplar("EJ-0004"), ana.id()));
        prestamos.flush();

        assertEquals(2, contar(ana, EstadoPrestamo.ACTIVO));
        assertEquals(1, contar(ana, EstadoPrestamo.DEVUELTO));
        assertEquals(0, contar(luis, EstadoPrestamo.ACTIVO));
    }

    // --- Las reglas de la tabla (V9) ---

    @Test
    void unaFilaCorrectaSeGuarda() {
        long usuarioId = estudiante("regla-correcta@example.com").id();

        assertDoesNotThrow(() -> insertar(usuarioId, "ACTIVO", INICIO.plusDays(30), null));
    }

    @Test
    void seRechazanEstadosDesconocidos() {
        long usuarioId = estudiante("regla-estado@example.com").id();

        assertThrows(DataIntegrityViolationException.class,
            () -> insertar(usuarioId, "PERDIDO", INICIO.plusDays(30), null));
    }

    @Test
    void unPrestamoActivoNoPuedeTenerFechaDeDevolucion() {
        long usuarioId = estudiante("regla-activo@example.com").id();

        assertThrows(DataIntegrityViolationException.class,
            () -> insertar(usuarioId, "ACTIVO", INICIO.plusDays(30), INICIO.plusDays(3)));
    }

    @Test
    void unPrestamoDevueltoTieneQueTenerFechaDeDevolucion() {
        long usuarioId = estudiante("regla-devuelto@example.com").id();

        assertThrows(DataIntegrityViolationException.class,
            () -> insertar(usuarioId, "DEVUELTO", INICIO.plusDays(30), null));
    }

    @Test
    void elVencimientoNoPuedeSerAnteriorAlPrestamo() {
        long usuarioId = estudiante("regla-vencimiento@example.com").id();

        assertThrows(DataIntegrityViolationException.class,
            () -> insertar(usuarioId, "ACTIVO", INICIO.minusDays(1), null));
    }

    @Test
    void elVencimientoEsObligatorio() {
        long usuarioId = estudiante("regla-sin-vencimiento@example.com").id();

        assertThrows(DataIntegrityViolationException.class,
            () -> insertar(usuarioId, "ACTIVO", null, null));
    }
}
