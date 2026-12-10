package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.aviso.AvisoService;
import com.biblioteca.prestamos.catalogo.CatalogoRemoto;
import com.biblioteca.prestamos.catalogo.LibroNoEncontradoException;
import com.biblioteca.prestamos.catalogo.LibroResumen;
import com.biblioteca.prestamos.configuracion.ConfiguracionPrestamos;
import com.biblioteca.prestamos.configuracion.ConfiguracionPrestamosService;
import com.biblioteca.prestamos.espera.EstadoSolicitudEspera;
import com.biblioteca.prestamos.espera.SolicitudEspera;
import com.biblioteca.prestamos.espera.SolicitudEsperaRepository;
import com.biblioteca.prestamos.pruebas.TransaccionesSinBaseDeDatos;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.ServicioNoDisponibleException;
import com.biblioteca.prestamos.usuarios.UsuarioNoValidoException;
import com.biblioteca.prestamos.usuarios.UsuariosRemotos;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PrestamoServiceUnitTests {
    private static final long USUARIO_ID = 1L;
    private static final long LIBRO_ID = 2L;
    private static final long EJEMPLAR_ID = 3L;
    private static final long PRESTAMO_ID = 4L;

    @Mock PrestamoRepository prestamos;
    @Mock UsuariosRemotos usuarios;
    @Mock CatalogoRemoto catalogo;
    @Mock SolicitudEsperaRepository solicitudes;
    @Mock EjemplarCirculacionRepository circulacion;
    @Mock OutboxEjemplares outbox;
    @Mock ConfiguracionPrestamosService configuracion;
    @Mock AvisoService avisos;
    TransaccionesSinBaseDeDatos transacciones;
    PrestamoService servicio;

    private EstadoUsuario estudiante;
    private Prestamo prestamo;
    private EjemplarCirculacion copia;

    @BeforeEach
    void prepararEntidades() {
        transacciones = new TransaccionesSinBaseDeDatos();
        servicio = new PrestamoService(prestamos, usuarios, catalogo, solicitudes, transacciones, circulacion, outbox,
            configuracion, avisos);
        // Configuración inicial (30 días, 5 préstamos, 2 renovaciones); algunas pruebas la cambian (US18)
        lenient().when(configuracion.vigente()).thenReturn(new ConfiguracionPrestamos(30, 5, 2));
        estudiante = new EstadoUsuario(USUARIO_ID, true, "STUDENT");
        copia = new EjemplarCirculacion(EJEMPLAR_ID, LIBRO_ID);
        copia.setCodigo("EJ-1");
        prestamo = new Prestamo(copia, estudiante.id());
        ReflectionTestUtils.setField(prestamo, "id", PRESTAMO_ID);
    }

    private static CatalogoRemoto.Titulos titulo(String titulo) {
        return new CatalogoRemoto.Titulos(Map.of(LIBRO_ID, titulo), true);
    }

    // --- Préstamo ---

    @Test
    void prestaConCuatroPrestamosActivos() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(prestamos.countByUsuarioIdAndEstado(USUARIO_ID, EstadoPrestamo.ACTIVO)).thenReturn(4L);
        when(circulacion.existsByLibroId(LIBRO_ID)).thenReturn(true);
        when(circulacion.findLibres(LIBRO_ID)).thenReturn(List.of(copia));
        when(prestamos.saveAndFlush(any(Prestamo.class))).thenAnswer(inv -> inv.getArgument(0));
        when(catalogo.titulos(List.of(LIBRO_ID))).thenReturn(titulo("Libro"));

        PrestamoResponse respuesta = servicio.prestar(USUARIO_ID, LIBRO_ID);

        ArgumentCaptor<Prestamo> guardado = ArgumentCaptor.forClass(Prestamo.class);
        verify(prestamos).saveAndFlush(guardado.capture());
        verify(outbox).registrar(copia);
        assertEquals(EjemplarCirculacion.PRESTADO, copia.getEstado());
        assertEquals(1, copia.getVersion());
        assertEquals(USUARIO_ID, guardado.getValue().getUsuarioId());
        assertSame(copia, guardado.getValue().getEjemplar());
        assertEquals(1, transacciones.confirmadas());
        assertEquals(EstadoPrestamo.ACTIVO, respuesta.estado());
        assertEquals(LIBRO_ID, respuesta.libroId());
        assertEquals("Libro", respuesta.titulo());
        assertFalse(respuesta.datosIncompletos());
        assertEquals("EJ-1", respuesta.ejemplarCodigo());
        assertEquals(respuesta.fechaPrestamo().plusDays(30), respuesta.fechaVencimiento());
    }

    @Test
    void siCatalogoNoDaElTituloElPrestamoSeHaceIgualMarcadoIncompleto() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(circulacion.existsByLibroId(LIBRO_ID)).thenReturn(true);
        when(circulacion.findLibres(LIBRO_ID)).thenReturn(List.of(copia));
        when(prestamos.saveAndFlush(any(Prestamo.class))).thenAnswer(inv -> inv.getArgument(0));
        when(catalogo.titulos(List.of(LIBRO_ID))).thenReturn(new CatalogoRemoto.Titulos(Map.of(), false));

        PrestamoResponse respuesta = servicio.prestar(USUARIO_ID, LIBRO_ID);

        assertNull(respuesta.titulo());
        assertTrue(respuesta.datosIncompletos());
        assertEquals(1, transacciones.confirmadas());
    }

    @Test
    void rechazaConCincoPrestamosActivosSinGuardar() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(prestamos.countByUsuarioIdAndEstado(USUARIO_ID, EstadoPrestamo.ACTIVO)).thenReturn(5L);

        assertThrows(LimitePrestamosException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));
        verify(prestamos, never()).saveAndFlush(any());
        assertEquals(EjemplarCirculacion.DISPONIBLE, copia.getEstado());
    }

    // --- Reglas configurables (US18) ---

    @Test
    void elVencimientoUsaLaDuracionConfigurada() {
        when(configuracion.vigente()).thenReturn(new ConfiguracionPrestamos(14, 5, 2));
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(circulacion.existsByLibroId(LIBRO_ID)).thenReturn(true);
        when(circulacion.findLibres(LIBRO_ID)).thenReturn(List.of(copia));
        when(prestamos.saveAndFlush(any(Prestamo.class))).thenAnswer(inv -> inv.getArgument(0));
        when(catalogo.titulos(List.of(LIBRO_ID))).thenReturn(titulo("Libro"));

        PrestamoResponse respuesta = servicio.prestar(USUARIO_ID, LIBRO_ID);

        assertEquals(respuesta.fechaPrestamo().plusDays(14), respuesta.fechaVencimiento());
    }

    @Test
    void elLimiteDePrestamosActivosEsElConfigurado() {
        when(configuracion.vigente()).thenReturn(new ConfiguracionPrestamos(30, 2, 2));
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(prestamos.countByUsuarioIdAndEstado(USUARIO_ID, EstadoPrestamo.ACTIVO)).thenReturn(2L);

        LimitePrestamosException error = assertThrows(LimitePrestamosException.class,
            () -> servicio.prestar(USUARIO_ID, LIBRO_ID));
        assertEquals("Has alcanzado el límite de 2 préstamos activos.", error.getMessage());
        verify(prestamos, never()).saveAndFlush(any());
        assertEquals(EjemplarCirculacion.DISPONIBLE, copia.getEstado());
    }

    @Test
    void conUnLimiteMayorSePermiteElSextoPrestamo() {
        when(configuracion.vigente()).thenReturn(new ConfiguracionPrestamos(30, 8, 2));
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(prestamos.countByUsuarioIdAndEstado(USUARIO_ID, EstadoPrestamo.ACTIVO)).thenReturn(5L);
        when(circulacion.existsByLibroId(LIBRO_ID)).thenReturn(true);
        when(circulacion.findLibres(LIBRO_ID)).thenReturn(List.of(copia));
        when(prestamos.saveAndFlush(any(Prestamo.class))).thenAnswer(inv -> inv.getArgument(0));
        when(catalogo.titulos(List.of(LIBRO_ID))).thenReturn(titulo("Libro"));

        PrestamoResponse respuesta = servicio.prestar(USUARIO_ID, LIBRO_ID);

        assertEquals(EstadoPrestamo.ACTIVO, respuesta.estado());
        verify(prestamos).saveAndFlush(any(Prestamo.class));
    }

    @Test
    void rechazaPrestamosVencidosSinGuardar() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(prestamos.tienePrestamosVencidos(USUARIO_ID)).thenReturn(true);

        assertThrows(PrestamosVencidosException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));
        verify(prestamos, never()).saveAndFlush(any());
        assertEquals(1, transacciones.revertidas());
        verifyNoInteractions(circulacion, avisos, outbox, catalogo);
        assertEquals(EjemplarCirculacion.DISPONIBLE, copia.getEstado());
    }

    @Test
    void rechazaSiNoHayEjemplaresLibresSinGuardar() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(circulacion.existsByLibroId(LIBRO_ID)).thenReturn(true);
        when(circulacion.findLibres(LIBRO_ID)).thenReturn(List.of());

        assertThrows(SinEjemplaresDisponiblesException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));
        verify(prestamos, never()).saveAndFlush(any());
        assertEquals(1, transacciones.revertidas());
        verifyNoInteractions(catalogo);
    }

    @Test
    void libroRetiradoEnCirculacionDevuelveNoEncontrado() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(circulacion.existsByLibroId(LIBRO_ID)).thenReturn(true);
        when(circulacion.existsByLibroIdAndLibroRetiradoTrue(LIBRO_ID)).thenReturn(true);

        assertThrows(LibroNoEncontradoException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));
        verify(circulacion, never()).findLibres(any());
        verifyNoInteractions(outbox, catalogo);
        assertEquals(1, transacciones.revertidas());
    }

    @Test
    void sinCopiasEnCirculacionCatalogoDecideEntre404Y409() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(circulacion.existsByLibroId(LIBRO_ID)).thenReturn(false);

        when(catalogo.libro(LIBRO_ID)).thenReturn(Optional.of(new LibroResumen(LIBRO_ID, "Libro", "A", null, false)));
        assertThrows(SinEjemplaresDisponiblesException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));

        when(catalogo.libro(LIBRO_ID)).thenReturn(Optional.of(new LibroResumen(LIBRO_ID, "Libro", "A", null, true)));
        assertThrows(LibroNoEncontradoException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));

        when(catalogo.libro(LIBRO_ID)).thenReturn(Optional.empty());
        assertThrows(LibroNoEncontradoException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));

        when(catalogo.libro(LIBRO_ID)).thenThrow(new ServicioNoDisponibleException("catálogo", null));
        assertThrows(ServicioNoDisponibleException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));

        verify(prestamos, never()).saveAndFlush(any());
        verifyNoInteractions(outbox);
    }

    @Test
    void usuarioDesconocidoEnUsuariosNoPuedePedirPrestado() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.empty());

        assertThrows(UsuarioNoValidoException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));
        verifyNoInteractions(prestamos, solicitudes, catalogo, circulacion);
    }

    @Test
    void siUsuariosNoRespondeNoSeAbreLaTransaccion() {
        when(usuarios.estado(USUARIO_ID)).thenThrow(new ServicioNoDisponibleException("usuarios", null));

        assertThrows(ServicioNoDisponibleException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));
        verifyNoInteractions(prestamos, solicitudes, catalogo, circulacion);
        assertEquals(0, transacciones.confirmadas() + transacciones.revertidas());
    }

    // --- Mis préstamos ---

    @Test
    void misPrestamosPideLosTitulosEnUnaLlamadaYSeDegradaSiCatalogoFalla() {
        LocalDateTime ahora = LocalDateTime.now();
        var activo = new PrestamoListadoResponse.Fila(10L, LIBRO_ID, ahora, ahora.plusDays(30), null, EstadoPrestamo.ACTIVO, 0);
        var devuelto = new PrestamoListadoResponse.Fila(11L, LIBRO_ID, ahora, ahora.plusDays(30), ahora, EstadoPrestamo.DEVUELTO, 0);
        when(prestamos.listarPropios(USUARIO_ID)).thenReturn(List.of(activo, devuelto));
        when(catalogo.titulos(List.of(LIBRO_ID))).thenReturn(titulo("Libro"), new CatalogoRemoto.Titulos(Map.of(), false));

        MisPrestamosResponse completos = servicio.misPrestamos(USUARIO_ID);
        assertEquals("Libro", completos.activos().getFirst().titulo());
        assertEquals("Libro", completos.historial().getFirst().titulo());
        assertFalse(completos.datosIncompletos());

        MisPrestamosResponse degradados = servicio.misPrestamos(USUARIO_ID);
        assertNull(degradados.activos().getFirst().titulo());
        assertEquals(LIBRO_ID, degradados.activos().getFirst().libroId());
        assertTrue(degradados.datosIncompletos());
    }

    // --- Devolución ---

    @Test
    void devuelveElPrestamoYLiberaElEjemplar() {
        prepararDevolucion(prestamo);
        when(solicitudes.findByLibroIdAndEstadoOrderByFechaSolicitudAscIdAsc(LIBRO_ID, EstadoSolicitudEspera.PENDIENTE))
            .thenReturn(List.of());

        DevolucionResponse respuesta = servicio.devolver(USUARIO_ID, PRESTAMO_ID);

        assertEquals(PRESTAMO_ID, respuesta.id());
        assertEquals(EstadoPrestamo.DEVUELTO, respuesta.estado());
        assertNotNull(respuesta.fechaDevolucion());
        assertEquals(respuesta.fechaDevolucion(), prestamo.getFechaDevolucion());
        verify(prestamos).flush();
        verify(prestamos, never()).saveAndFlush(any());
        assertEquals(EjemplarCirculacion.DISPONIBLE, copia.getEstado());
        assertEquals(2, copia.getVersion());
        verify(outbox).registrar(copia);
        // Sin cola de espera no hace falta preguntar a Usuarios ni a Catálogo.
        verifyNoInteractions(usuarios, catalogo);
    }

    @Test
    void rechazaPrestamoInexistenteSinModificar() {
        copia.prestar();
        when(prestamos.findPropioParaActualizar(PRESTAMO_ID, USUARIO_ID)).thenReturn(Optional.empty());

        assertThrows(PrestamoNoEncontradoException.class, () -> servicio.devolver(USUARIO_ID, PRESTAMO_ID));
        comprobarSinCambios();
        verifyNoInteractions(catalogo, circulacion, outbox);
    }

    @Test
    void rechazaPrestamoDeOtroEstudianteSinModificar() {
        copia.prestar();
        long otroId = 9L;
        when(prestamos.findPropioParaActualizar(PRESTAMO_ID, otroId)).thenReturn(Optional.empty());

        assertThrows(PrestamoNoEncontradoException.class, () -> servicio.devolver(otroId, PRESTAMO_ID));
        comprobarSinCambios();
        verifyNoInteractions(catalogo, circulacion, outbox);
    }

    @Test
    void rechazaPrestamoYaDevueltoSinModificar() {
        prestamo.devolver();
        var fechaOriginal = prestamo.getFechaDevolucion();
        prepararDevolucion(prestamo);

        assertThrows(PrestamoYaDevueltoException.class, () -> servicio.devolver(USUARIO_ID, PRESTAMO_ID));
        assertEquals(EstadoPrestamo.DEVUELTO, prestamo.getEstado());
        assertEquals(fechaOriginal, prestamo.getFechaDevolucion());
        assertEquals(EjemplarCirculacion.PRESTADO, copia.getEstado());
        verificarSinEscrituras();
    }

    @Test
    void rechazaPrestamoActivoSobreCopiaLibreSinModificar() {
        when(prestamos.findPropioParaActualizar(PRESTAMO_ID, USUARIO_ID)).thenReturn(Optional.of(prestamo));

        assertThrows(IllegalStateException.class, () -> servicio.devolver(USUARIO_ID, PRESTAMO_ID));
        assertEquals(EstadoPrestamo.ACTIVO, prestamo.getEstado());
        assertEquals(EjemplarCirculacion.DISPONIBLE, copia.getEstado());
        verificarSinEscrituras();
        verifyNoInteractions(outbox);
    }

    @Test
    void liberaEjemplarSiNingunEstudianteDeLaColaEsElegible() {
        prepararDevolucion(prestamo);
        EstadoUsuario inactivo = new EstadoUsuario(10L, false, "STUDENT");
        SolicitudEspera solicitud = new SolicitudEspera(LIBRO_ID, inactivo.id());
        SolicitudEspera desconocido = new SolicitudEspera(LIBRO_ID, 12L);
        SolicitudEspera bibliotecario = new SolicitudEspera(LIBRO_ID, 13L);
        when(solicitudes.findByLibroIdAndEstadoOrderByFechaSolicitudAscIdAsc(LIBRO_ID, EstadoSolicitudEspera.PENDIENTE))
            .thenReturn(List.of(solicitud, desconocido, bibliotecario));
        // 12 no existe en Usuarios y 13 no es estudiante: ninguno es elegible.
        when(usuarios.estados(List.of(10L, 12L, 13L))).thenReturn(
            Map.of(10L, inactivo, 13L, new EstadoUsuario(13L, true, "LIBRARIAN")));

        servicio.devolver(USUARIO_ID, PRESTAMO_ID);

        assertEquals(EstadoPrestamo.DEVUELTO, prestamo.getEstado());
        assertEquals(EstadoSolicitudEspera.PENDIENTE, solicitud.getEstado());
        assertEquals(EjemplarCirculacion.DISPONIBLE, copia.getEstado());
        verify(prestamos, never()).saveAndFlush(any());
    }

    @Test
    void devuelveYAsignaAlPrimerEstudianteElegibleTrasUnoBloqueado() {
        prepararDevolucion(prestamo);
        EstadoUsuario bloqueado = new EstadoUsuario(10L, true, "STUDENT");
        EstadoUsuario elegible = new EstadoUsuario(11L, true, "STUDENT");
        SolicitudEspera primera = new SolicitudEspera(LIBRO_ID, bloqueado.id());
        SolicitudEspera segunda = new SolicitudEspera(LIBRO_ID, elegible.id());
        when(solicitudes.findByLibroIdAndEstadoOrderByFechaSolicitudAscIdAsc(LIBRO_ID, EstadoSolicitudEspera.PENDIENTE))
            .thenReturn(List.of(primera, segunda));
        when(usuarios.estados(List.of(10L, 11L))).thenReturn(Map.of(10L, bloqueado, 11L, elegible));
        when(prestamos.tienePrestamosVencidos(10L)).thenReturn(true);

        servicio.devolver(USUARIO_ID, PRESTAMO_ID);

        ArgumentCaptor<Prestamo> nuevo = ArgumentCaptor.forClass(Prestamo.class);
        verify(prestamos).saveAndFlush(nuevo.capture());
        assertEquals(11L, nuevo.getValue().getUsuarioId());
        assertSame(copia, nuevo.getValue().getEjemplar());
        assertEquals(EstadoPrestamo.DEVUELTO, prestamo.getEstado());
        assertEquals(EstadoSolicitudEspera.PENDIENTE, primera.getEstado());
        assertEquals(EstadoSolicitudEspera.ASIGNADA, segunda.getEstado());
        // Devuelta (versión 2) y prestada otra vez (versión 3): un único aviso con el estado final
        assertEquals(EjemplarCirculacion.PRESTADO, copia.getEstado());
        assertEquals(3, copia.getVersion());
        verify(outbox, times(1)).registrar(copia);
    }

    @Test
    void siUsuariosNoRespondeConColaLaDevolucionFallaParaRevertirse() {
        prepararDevolucion(prestamo);
        SolicitudEspera pendiente = new SolicitudEspera(LIBRO_ID, 10L);
        when(solicitudes.findByLibroIdAndEstadoOrderByFechaSolicitudAscIdAsc(LIBRO_ID, EstadoSolicitudEspera.PENDIENTE))
            .thenReturn(List.of(pendiente));
        when(usuarios.estados(List.of(10L))).thenThrow(new ServicioNoDisponibleException("usuarios", null));

        // La excepción sale del método @Transactional: Spring revierte la devolución (prueba de integración).
        assertThrows(ServicioNoDisponibleException.class, () -> servicio.devolver(USUARIO_ID, PRESTAMO_ID));
        verify(prestamos, never()).saveAndFlush(any());
        verifyNoInteractions(outbox);
        assertEquals(EstadoSolicitudEspera.PENDIENTE, pendiente.getEstado());
    }

    @Test
    void falloDeRestriccionAlGuardarSeTraduceASinEjemplaresYRevierteLaTransaccion() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(circulacion.existsByLibroId(LIBRO_ID)).thenReturn(true);
        when(circulacion.findLibres(LIBRO_ID)).thenReturn(List.of(copia));
        when(prestamos.saveAndFlush(any(Prestamo.class)))
            .thenThrow(new org.springframework.dao.DataIntegrityViolationException("copia ocupada"));

        assertThrows(SinEjemplaresDisponiblesException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));
        assertEquals(1, transacciones.revertidas());
        assertEquals(0, transacciones.confirmadas());
        verifyNoInteractions(avisos, outbox, catalogo);
        // El rollback de los datos reales se comprueba con PostgreSQL, no con estos mocks.
    }

    @Test
    void conMasDeCincoActivosTambienSeRechazaAntesDeBuscarUnaCopia() {
        when(usuarios.estado(USUARIO_ID)).thenReturn(Optional.of(estudiante));
        when(prestamos.countByUsuarioIdAndEstado(USUARIO_ID, EstadoPrestamo.ACTIVO)).thenReturn(6L);

        assertThrows(LimitePrestamosException.class, () -> servicio.prestar(USUARIO_ID, LIBRO_ID));
        verify(prestamos, never()).saveAndFlush(any());
        verifyNoInteractions(circulacion, avisos, outbox, catalogo);
        assertEquals(1, transacciones.revertidas());
    }

    private void prepararDevolucion(Prestamo propio) {
        copia.prestar();
        when(prestamos.findPropioParaActualizar(PRESTAMO_ID, USUARIO_ID)).thenReturn(Optional.of(propio));
    }

    private void comprobarSinCambios() {
        assertEquals(EstadoPrestamo.ACTIVO, prestamo.getEstado());
        assertNull(prestamo.getFechaDevolucion());
        assertEquals(EjemplarCirculacion.PRESTADO, copia.getEstado());
        verificarSinEscrituras();
    }

    private void verificarSinEscrituras() {
        verify(prestamos, never()).flush();
        verify(prestamos, never()).saveAndFlush(any());
        verify(solicitudes, never()).findByLibroIdAndEstadoOrderByFechaSolicitudAscIdAsc(any(), any());
    }

    @Nested
    class Renovacion {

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
    void dosRenovacionesConsecutivasSumanSesentaDiasYLaTerceraNoCambiaNada() {
        prepararPrestamoPropio();

        servicio.renovar(USUARIO_ID, PRESTAMO_ID);
        RenovacionResponse segunda = servicio.renovar(USUARIO_ID, PRESTAMO_ID);

        comprobarRenovacion(segunda, VENCIMIENTO_FUTURO.plusDays(60), 2);
        comprobarRechazo("LIMITE_RENOVACIONES");
        assertEquals(VENCIMIENTO_FUTURO.plusDays(60), prestamo.getFechaVencimiento());
        assertEquals(2, prestamo.getNumeroRenovaciones());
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
}
