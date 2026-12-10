package com.biblioteca.prestamos.espera;

import com.biblioteca.prestamos.prestamo.*;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class ConcurrenciaEsperaIntegrationTests {
    @Autowired PrestamoService prestamosService;
    @Autowired SolicitudEsperaService espera;
    @Autowired UsuariosFalsos usuarios;
    @Autowired CirculacionDePrueba datosPrueba;
    @Autowired EjemplarCirculacionRepository copias;
    @Autowired PrestamoRepository prestamos;
    @Autowired SolicitudEsperaRepository solicitudes;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;

    record Datos(Long propietario, Long primero, Long segundo, Long libro,
                 Long prestamoA, Long prestamoB, Long solicitudA, Long solicitudB) {}

    private EstadoUsuario usuario() {
        return usuarios.estudiante();
    }

    private Long prestamo(long libro, EstadoUsuario propietario) {
        long ejemplar = datosPrueba.copia(libro, UUID.randomUUID().toString());
        datosPrueba.marcarPrestada(ejemplar);
        return prestamos.saveAndFlush(new Prestamo(copias.findById(ejemplar).orElseThrow(), propietario.id())).getId();
    }

    private Datos crear() {
        return new TransactionTemplate(manager).execute(status -> {
            EstadoUsuario propietario = usuario();
            EstadoUsuario primero = usuario();
            EstadoUsuario segundo = usuario();
            long libro = datosPrueba.libro("Concurrencia").id();
            Long prestamoA = prestamo(libro, propietario);
            Long prestamoB = prestamo(libro, propietario);
            Long solicitudA = espera.apuntarse(primero.id(), libro).id();
            Long solicitudB = espera.apuntarse(segundo.id(), libro).id();
            return new Datos(propietario.id(), primero.id(), segundo.id(), libro,
                    prestamoA, prestamoB, solicitudA, solicitudB);
        });
    }

    // Cada tarea llama a un servicio transaccional desde un hilo diferente.
    private void simultaneamente(Runnable primera, Runnable segunda) throws Exception {
        ExecutorService ejecutor = Executors.newFixedThreadPool(2);
        CountDownLatch preparados = new CountDownLatch(2);
        CountDownLatch inicio = new CountDownLatch(1);
        try {
            Callable<Void> a = () -> {
                preparados.countDown();
                inicio.await();
                primera.run();
                return null;
            };
            Callable<Void> b = () -> {
                preparados.countDown();
                inicio.await();
                segunda.run();
                return null;
            };
            Future<Void> resultadoA = ejecutor.submit(a);
            Future<Void> resultadoB = ejecutor.submit(b);
            assertTrue(preparados.await(10, TimeUnit.SECONDS));
            inicio.countDown();
            resultadoA.get(20, TimeUnit.SECONDS);
            resultadoB.get(20, TimeUnit.SECONDS);
        } finally {
            inicio.countDown();
            ejecutor.shutdownNow();
            ejecutor.awaitTermination(20, TimeUnit.SECONDS);
        }
    }

    private void limpiar(Datos datos) {
        datosPrueba.borrar(datos.libro());
    }

    private void comprobarEjemplaresSinDuplicados(Datos datos) {
        Long duplicados = jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT p.ejemplar_id FROM prestamos p "
                + "JOIN ejemplares_circulacion e ON e.ejemplar_id = p.ejemplar_id WHERE e.libro_id = ? AND p.estado = 'ACTIVO' "
                + "GROUP BY p.ejemplar_id HAVING COUNT(*) > 1) duplicados", Long.class, datos.libro());
        assertEquals(0L, duplicados);
    }

    @Test
    void dosEjemplaresDevueltosSeAsignanAEstudiantesDistintos() throws Exception {
        Datos datos = crear();
        try {
            simultaneamente(
                    () -> prestamosService.devolver(datos.propietario(), datos.prestamoA()),
                    () -> prestamosService.devolver(datos.propietario(), datos.prestamoB()));
            assertEquals(1, prestamos.countByUsuarioIdAndEstado(datos.primero(), EstadoPrestamo.ACTIVO));
            assertEquals(1, prestamos.countByUsuarioIdAndEstado(datos.segundo(), EstadoPrestamo.ACTIVO));
            assertEquals(EstadoSolicitudEspera.ASIGNADA, solicitudes.findById(datos.solicitudA()).orElseThrow().getEstado());
            assertEquals(EstadoSolicitudEspera.ASIGNADA, solicitudes.findById(datos.solicitudB()).orElseThrow().getEstado());
            comprobarEjemplaresSinDuplicados(datos);
        } finally { limpiar(datos); }
    }

    private void devolverSiSigueActivo(Datos datos) {
        try {
            prestamosService.devolver(datos.propietario(), datos.prestamoA());
        } catch (PrestamoYaDevueltoException esperado) {
            // La otra petición ya confirmó esta misma devolución.
        }
    }

    @Test
    void dosPeticionesDeLaMismaDevolucionSoloAsignanUnaVez() throws Exception {
        Datos datos = crear();
        try {
            simultaneamente(() -> devolverSiSigueActivo(datos), () -> devolverSiSigueActivo(datos));
            assertEquals(1, prestamos.countByUsuarioIdAndEstado(datos.primero(), EstadoPrestamo.ACTIVO));
            assertEquals(0, prestamos.countByUsuarioIdAndEstado(datos.segundo(), EstadoPrestamo.ACTIVO));
            assertEquals(EstadoSolicitudEspera.PENDIENTE, solicitudes.findById(datos.solicitudB()).orElseThrow().getEstado());
            comprobarEjemplaresSinDuplicados(datos);
        } finally { limpiar(datos); }
    }

    @Test
    void cancelacionYDevolucionMantienenUnResultadoConsistente() throws Exception {
        Datos datos = crear();
        try {
            simultaneamente(
                    () -> {
                        try { espera.cancelar(datos.primero(), datos.solicitudA()); }
                        catch (SolicitudEsperaRechazadaException ex) {
                            assertEquals("SOLICITUD_ASIGNADA", ex.getCodigo());
                        }
                    },
                    () -> prestamosService.devolver(datos.propietario(), datos.prestamoA()));
            EstadoSolicitudEspera estado = solicitudes.findById(datos.solicitudA()).orElseThrow().getEstado();
            assertTrue(estado == EstadoSolicitudEspera.ASIGNADA || estado == EstadoSolicitudEspera.CANCELADA);
            assertEquals(estado == EstadoSolicitudEspera.ASIGNADA ? 1 : 0,
                    prestamos.countByUsuarioIdAndEstado(datos.primero(), EstadoPrestamo.ACTIVO));
            assertEquals(estado == EstadoSolicitudEspera.CANCELADA ? 1 : 0,
                    prestamos.countByUsuarioIdAndEstado(datos.segundo(), EstadoPrestamo.ACTIVO));
            comprobarEjemplaresSinDuplicados(datos);
        } finally { limpiar(datos); }
    }
}
