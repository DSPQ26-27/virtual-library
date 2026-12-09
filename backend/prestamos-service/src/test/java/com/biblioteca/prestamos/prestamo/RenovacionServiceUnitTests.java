package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.aviso.AvisoService;
import com.biblioteca.prestamos.catalogo.CatalogoRemoto;
import com.biblioteca.prestamos.configuracion.ConfiguracionPrestamos;
import com.biblioteca.prestamos.configuracion.ConfiguracionPrestamosService;
import com.biblioteca.prestamos.espera.EstadoSolicitudEspera;
import com.biblioteca.prestamos.espera.SolicitudEsperaRepository;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.pruebas.TransaccionesSinBaseDeDatos;
import com.biblioteca.prestamos.usuarios.ServicioNoDisponibleException;
import com.biblioteca.prestamos.usuarios.UsuariosRemotos;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RenovacionServiceUnitTests {
    private static final long USUARIO_ID = 1L;
    private static final long LIBRO_ID = 2L;
    private static final long PRESTAMO_ID = 3L;
    private static final LocalDateTime VENCIMIENTO_FUTURO = LocalDateTime.of(2099, 6, 15, 12, 0);

    @Mock PrestamoRepository prestamos;
    @Mock UsuariosRemotos usuarios;
    @Mock CatalogoRemoto catalogo;
    @Mock SolicitudEsperaRepository solicitudes;
    @Mock EjemplarCirculacionRepository circulacion;
    @Mock OutboxEjemplares outbox;
    @Mock ConfiguracionPrestamosService configuracion;
    @Mock AvisoService avisos;
    PrestamoService servicio;

    private EstadoUsuario estudiante;
    private Prestamo prestamo;

    @BeforeEach
    void preparar() {
        servicio = new PrestamoService(prestamos, usuarios, catalogo, solicitudes,
            new TransaccionesSinBaseDeDatos(), circulacion, outbox, configuracion, avisos);
        // Configuración inicial (30 días, 5 préstamos, 2 renovaciones); algunas pruebas la cambian (US18)
        lenient().when(configuracion.vigente()).thenReturn(new ConfiguracionPrestamos(30, 5, 2));
        estudiante = new EstadoUsuario(USUARIO_ID, true, "STUDENT");
        prestamo = new Prestamo(new EjemplarCirculacion(4L, LIBRO_ID), estudiante.id());
        ReflectionTestUtils.setField(prestamo, "id", PRESTAMO_ID);
        ReflectionTestUtils.setField(prestamo, "fechaVencimiento", VENCIMIENTO_FUTURO);
    }

    @Test
    void primeraRenovacionSumaTreintaDiasAlVencimientoAnterior() {
        prepararPrestamoPropio();
        RenovacionResponse resultado = servicio.renovar(USUARIO_ID, PRESTAMO_ID);
        comprobarRenovacion(resultado, VENCIMIENTO_FUTURO.plusDays(30), 1);
        verify(solicitudes).existsByLibroIdAndEstado(LIBRO_ID, EstadoSolicitudEspera.PENDIENTE);
        verifyNoInteractions(catalogo);
    }

    @Test
    void segundaRenovacionSumaTreintaDiasAlUltimoVencimiento() {
        prestamo.renovar(30);
        LocalDateTime anterior = prestamo.getFechaVencimiento();
        prepararPrestamoPropio();
        RenovacionResponse resultado = servicio.renovar(USUARIO_ID, PRESTAMO_ID);
        comprobarRenovacion(resultado, anterior.plusDays(30), 2);
    }

    @Test
    void rechazaTerceraRenovacionSinModificarElPrestamo() {
        prestamo.renovar(30);
        prestamo.renovar(30);
        prepararPrestamoPropio();
        RenovacionRechazadaException error = comprobarRechazo("LIMITE_RENOVACIONES");
        assertEquals("Has alcanzado el límite de 2 renovaciones.", error.getMessage());
    }

    // --- Reglas configurables (US18) ---

    @Test
    void laRenovacionAmpliaConLaDuracionConfigurada() {
        when(configuracion.vigente()).thenReturn(new ConfiguracionPrestamos(14, 5, 2));
        prepararPrestamoPropio();
        RenovacionResponse resultado = servicio.renovar(USUARIO_ID, PRESTAMO_ID);
        comprobarRenovacion(resultado, VENCIMIENTO_FUTURO.plusDays(14), 1);
    }

    @Test
    void conUnaRenovacionConfiguradaLaSegundaSeRechaza() {
        when(configuracion.vigente()).thenReturn(new ConfiguracionPrestamos(30, 5, 1));
        prestamo.renovar(30);
        prepararPrestamoPropio();
        RenovacionRechazadaException error = comprobarRechazo("LIMITE_RENOVACIONES");
        assertEquals("Has alcanzado el límite de 1 renovación.", error.getMessage());
    }

    @Test
    void conCeroRenovacionesConfiguradasNoSePuedeRenovar() {
        when(configuracion.vigente()).thenReturn(new ConfiguracionPrestamos(30, 5, 0));
        prepararPrestamoPropio();
        RenovacionRechazadaException error = comprobarRechazo("LIMITE_RENOVACIONES");
        assertEquals("Las renovaciones no están permitidas.", error.getMessage());
    }

    @Test
    void conMasRenovacionesConfiguradasSePermiteLaTercera() {
        when(configuracion.vigente()).thenReturn(new ConfiguracionPrestamos(30, 5, 4));
        prestamo.renovar(30);
        prestamo.renovar(30);
        LocalDateTime anterior = prestamo.getFechaVencimiento();
        prepararPrestamoPropio();
        RenovacionResponse resultado = servicio.renovar(USUARIO_ID, PRESTAMO_ID);
        comprobarRenovacion(resultado, anterior.plusDays(30), 3);
    }

    @Test
    void rechazaPrestamoDevueltoSinModificarlo() {
        prestamo.devolver();
        LocalDateTime devolucion = prestamo.getFechaDevolucion();
        prepararPrestamoPropio();
        comprobarRechazo("PRESTAMO_NO_ACTIVO");
        assertEquals(EstadoPrestamo.DEVUELTO, prestamo.getEstado());
        assertEquals(devolucion, prestamo.getFechaDevolucion());
    }

    @Test
    void rechazaPrestamoVencidoSinModificarlo() {
        ReflectionTestUtils.setField(prestamo, "fechaVencimiento", LocalDateTime.of(2000, 1, 1, 0, 0));
        prepararPrestamoPropio();
        comprobarRechazo("PRESTAMO_VENCIDO");
    }

    @Test
    void rechazaPrestamoInexistenteSinModificarlo() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(prestamos.findPropioParaActualizar(PRESTAMO_ID, USUARIO_ID)).thenReturn(Optional.empty());
        comprobarNoEncontrado(USUARIO_ID);
        verifyNoInteractions(catalogo);
    }

    @Test
    void rechazaPrestamoAjenoSinModificarlo() {
        long otroId = 9L;
        when(usuarios.estado(otroId)).thenReturn(Optional.of(new EstadoUsuario(otroId, true, "STUDENT")));
        when(prestamos.findPropioParaActualizar(PRESTAMO_ID, otroId)).thenReturn(Optional.empty());
        comprobarNoEncontrado(otroId);
        verify(prestamos).findPropioParaActualizar(PRESTAMO_ID, otroId);
        verifyNoInteractions(catalogo);
    }

    @Test
    void rechazaEstudianteInactivoSinModificarPrestamo() {
        estudiante = new EstadoUsuario(USUARIO_ID, false, "STUDENT");
        prepararPrestamoPropio();
        comprobarRechazo("ESTUDIANTE_BLOQUEADO");
    }

    @Test
    void usuarioDesconocidoEnUsuariosSeTrataComoPrestamoNoEncontrado() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.empty());
        comprobarNoEncontrado(USUARIO_ID);
        verifyNoInteractions(solicitudes, catalogo);
    }

    @Test
    void siUsuariosNoRespondeNoSeAbreLaTransaccionNiSeModifica() {
        when(usuarios.estado(USUARIO_ID)).thenThrow(new ServicioNoDisponibleException("usuarios", null));
        LocalDateTime fecha = prestamo.getFechaVencimiento();
        assertThrows(ServicioNoDisponibleException.class, () -> servicio.renovar(USUARIO_ID, PRESTAMO_ID));
        comprobarSinCambios(fecha, 0, EstadoPrestamo.ACTIVO, null);
        verifyNoInteractions(prestamos, solicitudes, catalogo);
    }

    @Test
    void rechazaEstudianteConOtroPrestamoVencidoSinModificarPrestamo() {
        prepararPrestamoPropio();
        when(prestamos.tienePrestamosVencidos(USUARIO_ID)).thenReturn(true);
        comprobarRechazo("ESTUDIANTE_BLOQUEADO");
    }

    @Test
    void rechazaSolicitudPendienteSinEjemplaresLibres() {
        prepararPrestamoPropio();
        when(solicitudes.existsByLibroIdAndEstado(LIBRO_ID, EstadoSolicitudEspera.PENDIENTE)).thenReturn(true);
        when(circulacion.hayLibres(LIBRO_ID)).thenReturn(false);
        comprobarRechazo("LISTA_ESPERA_PENDIENTE");
        verify(circulacion).hayLibres(LIBRO_ID);
    }

    @Test
    void permiteSolicitudPendienteSiHayOtroEjemplarLibre() {
        prepararPrestamoPropio();
        when(solicitudes.existsByLibroIdAndEstado(LIBRO_ID, EstadoSolicitudEspera.PENDIENTE)).thenReturn(true);
        when(circulacion.hayLibres(LIBRO_ID)).thenReturn(true);

        RenovacionResponse resultado = servicio.renovar(USUARIO_ID, PRESTAMO_ID);

        comprobarRenovacion(resultado, VENCIMIENTO_FUTURO.plusDays(30), 1);
        verify(circulacion).hayLibres(LIBRO_ID);
        verifyNoInteractions(outbox);
    }

    private void prepararPrestamoPropio() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(prestamos.findPropioParaActualizar(PRESTAMO_ID, USUARIO_ID)).thenReturn(Optional.of(prestamo));
        // Solo se consulta si el préstamo pasa las reglas previas
        lenient().when(circulacion.findById(4L)).thenReturn(Optional.of(new EjemplarCirculacion(4L, LIBRO_ID)));
    }

    private void comprobarRenovacion(RenovacionResponse resultado, LocalDateTime fecha, int contador) {
        assertEquals(PRESTAMO_ID, resultado.id());
        assertEquals(EstadoPrestamo.ACTIVO, resultado.estado());
        assertEquals(contador, resultado.numeroRenovaciones());
        assertEquals(fecha, resultado.fechaVencimiento());
        assertEquals(contador, prestamo.getNumeroRenovaciones());
        assertEquals(fecha, prestamo.getFechaVencimiento());
    }

    private RenovacionRechazadaException comprobarRechazo(String codigo) {
        LocalDateTime fecha = prestamo.getFechaVencimiento();
        int contador = prestamo.getNumeroRenovaciones();
        EstadoPrestamo estado = prestamo.getEstado();
        LocalDateTime devolucion = prestamo.getFechaDevolucion();
        RenovacionRechazadaException error = assertThrows(RenovacionRechazadaException.class,
            () -> servicio.renovar(USUARIO_ID, PRESTAMO_ID));
        assertEquals(codigo, error.getCodigo());
        comprobarSinCambios(fecha, contador, estado, devolucion);
        return error;
    }

    private void comprobarNoEncontrado(long usuarioId) {
        LocalDateTime fecha = prestamo.getFechaVencimiento();
        int contador = prestamo.getNumeroRenovaciones();
        assertThrows(PrestamoNoEncontradoException.class, () -> servicio.renovar(usuarioId, PRESTAMO_ID));
        comprobarSinCambios(fecha, contador, EstadoPrestamo.ACTIVO, null);
    }

    private void comprobarSinCambios(LocalDateTime fecha, int contador, EstadoPrestamo estado, LocalDateTime devolucion) {
        assertEquals(fecha, prestamo.getFechaVencimiento());
        assertEquals(contador, prestamo.getNumeroRenovaciones());
        assertEquals(estado, prestamo.getEstado());
        assertEquals(devolucion, prestamo.getFechaDevolucion());
        verify(prestamos, never()).save(any());
        verify(prestamos, never()).saveAndFlush(any());
        verify(prestamos, never()).flush();
    }
}
