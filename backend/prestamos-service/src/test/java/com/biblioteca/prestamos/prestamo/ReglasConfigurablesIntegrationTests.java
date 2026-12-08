package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.configuracion.ConfiguracionPrestamosService;
import com.biblioteca.prestamos.espera.SolicitudEsperaService;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Reglas de préstamo configurables aplicadas de punta a punta (US18, #155) con H2: el administrador cambia
 * la configuración y los préstamos, renovaciones y asignaciones FIFO nuevas usan los valores vigentes,
 * mientras que los préstamos ya hechos conservan sus fechas. Cada prueba se deshace al terminar, así que la
 * configuración vuelve a 30 días, 5 préstamos y 2 renovaciones.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ReglasConfigurablesIntegrationTests {

    private static final long ADMIN_ID = 99L;
    private static final String ADMIN = "Admin de pruebas";

    @Autowired PrestamoService servicio;
    @Autowired PrestamoRepository prestamos;
    @Autowired ConfiguracionPrestamosService configuracion;
    @Autowired SolicitudEsperaService espera;
    @Autowired UsuariosFalsos usuarios;
    @Autowired CirculacionDePrueba datos;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entityManager;

    /** Libro nuevo con tantas copias disponibles como se pidan; devuelve su id. */
    private long libroConCopias(int copias) {
        String[] codigos = new String[copias];
        for (int i = 0; i < copias; i++) codigos[i] = "RG-" + UUID.randomUUID();
        return datos.libro("Reglas configurables", codigos).id();
    }

    private void configurar(int dias, int maxPrestamos, int maxRenovaciones) {
        configuracion.actualizar(dias, maxPrestamos, maxRenovaciones, ADMIN_ID, ADMIN);
    }

    /** Vencimiento guardado en la tabla (no el del objeto en memoria). */
    private Timestamp vencimientoGuardado(long prestamoId) {
        entityManager.flush();
        return jdbc.queryForObject("SELECT fecha_vencimiento FROM prestamos WHERE id = ?", Timestamp.class, prestamoId);
    }

    @Test
    void unPrestamoNuevoVenceConLaDuracionConfigurada() {
        configurar(14, 5, 2);
        EstadoUsuario ana = usuarios.estudiante();

        PrestamoResponse prestamo = servicio.prestar(ana.id(), libroConCopias(1));

        assertEquals(prestamo.fechaPrestamo().plusDays(14), prestamo.fechaVencimiento());
    }

    @Test
    void losPrestamosExistentesConservanSusFechasAlCambiarLaConfiguracion() {
        EstadoUsuario ana = usuarios.estudiante();
        PrestamoResponse anterior = servicio.prestar(ana.id(), libroConCopias(1));
        assertEquals(anterior.fechaPrestamo().plusDays(30), anterior.fechaVencimiento());
        Timestamp vencimientoAntes = vencimientoGuardado(anterior.id());

        configurar(7, 5, 2);
        entityManager.flush();
        entityManager.clear();

        // El préstamo anterior no cambia; solo el nuevo usa los 7 días
        assertEquals(vencimientoAntes, vencimientoGuardado(anterior.id()));
        PrestamoResponse nuevo = servicio.prestar(ana.id(), libroConCopias(1));
        assertEquals(nuevo.fechaPrestamo().plusDays(7), nuevo.fechaVencimiento());
    }

    @Test
    void elMaximoConfiguradoLimitaLosPrestamosActivos() {
        configurar(30, 2, 2);
        EstadoUsuario ana = usuarios.estudiante();
        servicio.prestar(ana.id(), libroConCopias(1));
        servicio.prestar(ana.id(), libroConCopias(1));
        long tercero = libroConCopias(1);

        LimitePrestamosException error = assertThrows(LimitePrestamosException.class,
            () -> servicio.prestar(ana.id(), tercero));
        assertEquals("Has alcanzado el límite de 2 préstamos activos.", error.getMessage());
        assertEquals(2, prestamos.countByUsuarioIdAndEstado(ana.id(), EstadoPrestamo.ACTIVO));

        // Si el administrador sube el máximo, el mismo préstamo ya se permite
        configurar(30, 3, 2);
        servicio.prestar(ana.id(), tercero);
        assertEquals(3, prestamos.countByUsuarioIdAndEstado(ana.id(), EstadoPrestamo.ACTIVO));
    }

    @Test
    void laRenovacionUsaLaDuracionYElMaximoConfigurados() {
        configurar(10, 5, 1);
        EstadoUsuario ana = usuarios.estudiante();
        PrestamoResponse prestamo = servicio.prestar(ana.id(), libroConCopias(1));

        RenovacionResponse renovacion = servicio.renovar(ana.id(), prestamo.id());
        assertEquals(prestamo.fechaVencimiento().plusDays(10), renovacion.fechaVencimiento());
        assertEquals(1, renovacion.numeroRenovaciones());

        RenovacionRechazadaException error = assertThrows(RenovacionRechazadaException.class,
            () -> servicio.renovar(ana.id(), prestamo.id()));
        assertEquals("LIMITE_RENOVACIONES", error.getCodigo());
        assertEquals("Has alcanzado el límite de 1 renovación.", error.getMessage());
    }

    @Test
    void conCeroRenovacionesNingunPrestamoSePuedeRenovar() {
        configurar(30, 5, 0);
        EstadoUsuario ana = usuarios.estudiante();
        PrestamoResponse prestamo = servicio.prestar(ana.id(), libroConCopias(1));

        RenovacionRechazadaException error = assertThrows(RenovacionRechazadaException.class,
            () -> servicio.renovar(ana.id(), prestamo.id()));
        assertEquals("Las renovaciones no están permitidas.", error.getMessage());
        assertEquals(0, prestamos.findById(prestamo.id()).orElseThrow().getNumeroRenovaciones());
    }

    @Test
    void conMasRenovacionesConfiguradasSePermitenMasDeDos() {
        configurar(30, 5, 3);
        EstadoUsuario ana = usuarios.estudiante();
        PrestamoResponse prestamo = servicio.prestar(ana.id(), libroConCopias(1));

        servicio.renovar(ana.id(), prestamo.id());
        servicio.renovar(ana.id(), prestamo.id());
        RenovacionResponse tercera = servicio.renovar(ana.id(), prestamo.id());

        assertEquals(3, tercera.numeroRenovaciones());
        // La migración V4 permite guardar más de 2 renovaciones
        entityManager.flush();
        assertEquals(3, jdbc.queryForObject("SELECT numero_renovaciones FROM prestamos WHERE id = ?",
            Integer.class, prestamo.id()));
    }

    @Test
    void laColaDeEsperaUsaElMaximoYLaDuracionConfigurados() {
        configurar(21, 1, 2);
        EstadoUsuario propietario = usuarios.estudiante();
        EstadoUsuario primero = usuarios.estudiante();
        EstadoUsuario segundo = usuarios.estudiante();
        long libro = libroConCopias(1);
        PrestamoResponse anterior = servicio.prestar(propietario.id(), libro);
        espera.apuntarse(primero.id(), libro);
        espera.apuntarse(segundo.id(), libro);
        // El primero de la cola llega al máximo configurado (1) con otro libro
        servicio.prestar(primero.id(), libroConCopias(1));

        servicio.devolver(propietario.id(), anterior.id());

        // Se salta al primero (no está por debajo del máximo) y se asigna al segundo, con 21 días
        assertEquals(1, prestamos.countByUsuarioIdAndEstado(primero.id(), EstadoPrestamo.ACTIVO));
        assertEquals(1, prestamos.countByUsuarioIdAndEstado(segundo.id(), EstadoPrestamo.ACTIVO));
        var asignado = prestamos.listarPropios(segundo.id()).get(0);
        assertEquals(libro, asignado.libroId());
        assertEquals(asignado.fechaPrestamo().plusDays(21), asignado.fechaVencimiento());
    }
}
