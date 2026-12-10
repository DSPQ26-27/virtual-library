package com.biblioteca.prestamos.espera;

import com.biblioteca.prestamos.prestamo.*;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import jakarta.persistence.EntityManager;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AsignacionFifoIntegrationTests {
    @Autowired PrestamoService servicio;
    @Autowired PrestamoRepository prestamos;
    @Autowired UsuariosFalsos usuarios;
    @Autowired CirculacionDePrueba datos;
    @Autowired EjemplarCirculacionRepository copias;
    @Autowired EntityManager entityManager;
    @Autowired SolicitudEsperaRepository solicitudes;
    @Autowired SolicitudEsperaService espera;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;

    private EstadoUsuario usuario() {
        return usuarios.estudiante();
    }

    private long libro() {
        return datos.libro("Prueba FIFO").id();
    }

    /** Préstamo activo de una copia nueva del libro (marcada PRESTADO en circulación). */
    private Prestamo prestamo(long libro, EstadoUsuario usuario) {
        long ejemplar = datos.copia(libro, UUID.randomUUID().toString());
        datos.marcarPrestada(ejemplar);
        return prestamos.saveAndFlush(new Prestamo(copias.findById(ejemplar).orElseThrow(), usuario.id()));
    }

    @Test
    void asignaPorOrdenYConservaHistorialConPrestamoDe30Dias() {
        EstadoUsuario propietario = usuario();
        EstadoUsuario primero = usuario();
        EstadoUsuario segundo = usuario();
        long libro = libro();
        Prestamo anterior = prestamo(libro, propietario);
        var a = espera.apuntarse(primero.id(), libro);
        var b = espera.apuntarse(segundo.id(), libro);
        servicio.devolver(propietario.id(), anterior.getId());
        assertEquals(EstadoPrestamo.DEVUELTO, anterior.getEstado());
        assertEquals(EstadoSolicitudEspera.ASIGNADA, solicitudes.findById(a.id()).orElseThrow().getEstado());
        assertEquals(EstadoSolicitudEspera.PENDIENTE, solicitudes.findById(b.id()).orElseThrow().getEstado());
        var listado = prestamos.listarPropios(primero.id()).get(0);
        Prestamo nuevo = prestamos.findById(listado.id()).orElseThrow();
        assertEquals(anterior.getEjemplar().getEjemplarId(), nuevo.getEjemplar().getEjemplarId());
        assertEquals(nuevo.getFechaPrestamo().plusDays(30), nuevo.getFechaVencimiento());
        assertEquals(EjemplarCirculacion.PRESTADO, nuevo.getEjemplar().getEstado());
        servicio.devolver(primero.id(), nuevo.getId());
        assertEquals(EstadoSolicitudEspera.ASIGNADA, solicitudes.findById(b.id()).orElseThrow().getEstado());
        assertEquals(1, prestamos.countByUsuarioIdAndEstado(segundo.id(), EstadoPrestamo.ACTIVO));
    }

    @ParameterizedTest
    @ValueSource(strings = {"INACTIVO", "VENCIDO", "LIMITE", "ROL"})
    void saltaNoElegiblesConservandoSuSolicitud(String motivo) {
        EstadoUsuario propietario = usuario();
        EstadoUsuario primero = usuario();
        EstadoUsuario segundo = usuario();
        long libro = libro();
        Prestamo anterior = prestamo(libro, propietario);
        var a = espera.apuntarse(primero.id(), libro);
        var b = espera.apuntarse(segundo.id(), libro);
        if (motivo.equals("INACTIVO")) usuarios.desactivar(primero.id());
        if (motivo.equals("ROL")) { usuarios.borrar(primero.id()); }
        if (motivo.equals("VENCIDO")) {
            Prestamo vencido = prestamo(libro(), primero);
            jdbc.update("UPDATE prestamos SET fecha_prestamo = ?, fecha_vencimiento = ? WHERE id = ?",
                    LocalDateTime.now().minusDays(40), LocalDateTime.now().minusDays(10), vencido.getId());
        }
        if (motivo.equals("LIMITE")) {
            for (int i = 0; i < 5; i++) prestamo(libro(), primero);
        }
        servicio.devolver(propietario.id(), anterior.getId());
        assertEquals(EstadoSolicitudEspera.PENDIENTE, solicitudes.findById(a.id()).orElseThrow().getEstado());
        assertEquals(EstadoSolicitudEspera.ASIGNADA, solicitudes.findById(b.id()).orElseThrow().getEstado());
    }

    @Test
    void libroRetiradoNoGeneraAsignaciones() {
        EstadoUsuario propietario = usuario();
        long libro = libro();
        Prestamo anterior = prestamo(libro, propietario);
        var solicitud = espera.apuntarse(usuario().id(), libro);
        long ejemplar = anterior.getEjemplar().getEjemplarId();
        entityManager.flush();
        datos.retirarLibro(libro);
        entityManager.clear();
        servicio.devolver(propietario.id(), anterior.getId());
        entityManager.flush();
        assertEquals("DISPONIBLE", datos.estado(ejemplar));
        assertEquals(EstadoSolicitudEspera.PENDIENTE, solicitudes.findById(solicitud.id()).orElseThrow().getEstado());
    }

    @Test
    void laFechaTienePrioridadSobreElIdentificador() {
        EstadoUsuario propietario = usuario();
        EstadoUsuario primeroInsertado = usuario();
        EstadoUsuario solicitudMasAntigua = usuario();
        long libro = libro();
        Prestamo anterior = prestamo(libro, propietario);
        var a = espera.apuntarse(primeroInsertado.id(), libro);
        var b = espera.apuntarse(solicitudMasAntigua.id(), libro);
        jdbc.update("UPDATE solicitudes_espera SET fecha_solicitud = ? WHERE id = ?",
                LocalDateTime.now().minusDays(1), a.id());
        jdbc.update("UPDATE solicitudes_espera SET fecha_solicitud = ? WHERE id = ?",
                LocalDateTime.now().minusDays(2), b.id());
        servicio.devolver(propietario.id(), anterior.getId());
        assertEquals(EstadoSolicitudEspera.ASIGNADA, solicitudes.findById(b.id()).orElseThrow().getEstado());
        assertEquals(EstadoSolicitudEspera.PENDIENTE, solicitudes.findById(a.id()).orElseThrow().getEstado());
    }

    @Test
    void desempataPorIdYOmiteSolicitudesCanceladas() {
        EstadoUsuario propietario = usuario();
        EstadoUsuario cancelado = usuario();
        EstadoUsuario primero = usuario();
        EstadoUsuario segundo = usuario();
        long libro = libro();
        Prestamo anterior = prestamo(libro, propietario);
        var cancelada = espera.apuntarse(cancelado.id(), libro);
        var a = espera.apuntarse(primero.id(), libro);
        var b = espera.apuntarse(segundo.id(), libro);
        espera.cancelar(cancelado.id(), cancelada.id());
        jdbc.update("UPDATE solicitudes_espera SET fecha_solicitud = ? WHERE libro_id = ?",
                LocalDateTime.now().minusDays(1), libro);
        servicio.devolver(propietario.id(), anterior.getId());
        assertEquals(EstadoSolicitudEspera.CANCELADA, solicitudes.findById(cancelada.id()).orElseThrow().getEstado());
        assertEquals(EstadoSolicitudEspera.ASIGNADA, solicitudes.findById(a.id()).orElseThrow().getEstado());
        assertEquals(EstadoSolicitudEspera.PENDIENTE, solicitudes.findById(b.id()).orElseThrow().getEstado());
    }

    @Test
    void siNadieEsElegibleLiberaElEjemplarYConservaLaEspera() {
        EstadoUsuario propietario = usuario();
        EstadoUsuario esperando = usuario();
        long libro = libro();
        Prestamo anterior = prestamo(libro, propietario);
        var solicitud = espera.apuntarse(esperando.id(), libro);
        usuarios.desactivar(esperando.id());
        servicio.devolver(propietario.id(), anterior.getId());
        assertEquals(EjemplarCirculacion.DISPONIBLE, anterior.getEjemplar().getEstado());
        assertEquals(EstadoSolicitudEspera.PENDIENTE, solicitudes.findById(solicitud.id()).orElseThrow().getEstado());
        assertEquals(0, prestamos.countByUsuarioIdAndEstado(esperando.id(), EstadoPrestamo.ACTIVO));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void dosDevolucionesSimultaneasNoSuperanCincoPrestamos() throws Exception {
        var tx = new TransactionTemplate(manager);
        record Datos(Long propietario, Long esperando, Long libroA, Long libroB, Long prestamoA, Long prestamoB) {}
        Datos datos = tx.execute(status -> {
            EstadoUsuario propietario = usuario();
            EstadoUsuario esperando = usuario();
            long a = libro();
            long b = libro();
            Prestamo prestamoA = prestamo(a, propietario);
            Prestamo prestamoB = prestamo(b, propietario);
            for (int i = 0; i < 4; i++) prestamo(a, esperando);
            espera.apuntarse(esperando.id(), a);
            espera.apuntarse(esperando.id(), b);
            return new Datos(propietario.id(), esperando.id(), a, b, prestamoA.getId(), prestamoB.getId());
        });
        ExecutorService ejecutor = Executors.newFixedThreadPool(2);
        CountDownLatch inicio = new CountDownLatch(1);
        try {
            Callable<Void> devolverA = () -> {
                inicio.await();
                servicio.devolver(datos.propietario(), datos.prestamoA());
                return null;
            };
            Callable<Void> devolverB = () -> {
                inicio.await();
                servicio.devolver(datos.propietario(), datos.prestamoB());
                return null;
            };
            Future<Void> a = ejecutor.submit(devolverA);
            Future<Void> b = ejecutor.submit(devolverB);
            inicio.countDown();
            a.get(20, TimeUnit.SECONDS);
            b.get(20, TimeUnit.SECONDS);
            assertEquals(5, prestamos.countByUsuarioIdAndEstado(datos.esperando(), EstadoPrestamo.ACTIVO));
            Long asignadas = jdbc.queryForObject("SELECT COUNT(*) FROM solicitudes_espera WHERE usuario_id = ? "
                    + "AND estado = 'ASIGNADA'", Long.class, datos.esperando());
            assertEquals(1L, asignadas);
        } finally {
            ejecutor.shutdownNow();
            ejecutor.awaitTermination(20, TimeUnit.SECONDS);
            jdbc.update("DELETE FROM solicitudes_espera WHERE usuario_id = ?", datos.esperando());
            jdbc.update("DELETE FROM prestamos WHERE usuario_id IN (?, ?)", datos.propietario(), datos.esperando());
            this.datos.borrar(datos.libroA());
            this.datos.borrar(datos.libroB());
        }
    }
}
