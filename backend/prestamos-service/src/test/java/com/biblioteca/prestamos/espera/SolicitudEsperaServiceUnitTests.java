package com.biblioteca.prestamos.espera;

import com.biblioteca.prestamos.catalogo.*;
import java.util.Map;
import com.biblioteca.prestamos.prestamo.EjemplarCirculacionRepository;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.pruebas.TransaccionesSinBaseDeDatos;
import com.biblioteca.prestamos.usuarios.ServicioNoDisponibleException;
import com.biblioteca.prestamos.usuarios.UsuarioNoValidoException;
import com.biblioteca.prestamos.usuarios.UsuariosRemotos;
import org.junit.jupiter.api.BeforeEach;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SolicitudEsperaServiceUnitTests {
    @Mock SolicitudEsperaRepository solicitudes;
    @Mock UsuariosRemotos usuarios;
    @Mock CatalogoRemoto catalogo;
    @Mock EjemplarCirculacionRepository ejemplares;
    final TransaccionesSinBaseDeDatos transacciones = new TransaccionesSinBaseDeDatos();
    SolicitudEsperaService servicio;
    EstadoUsuario estudiante = new EstadoUsuario(1L, true, "STUDENT");
    final LibroResumen libro = new LibroResumen(2L, "Libro", "Autor", null, false);

    @BeforeEach void crearServicio() {
        servicio = new SolicitudEsperaService(solicitudes, usuarios, catalogo, ejemplares, transacciones);
    }

    private void prepararAlta() {
        when(usuarios.estado(1L)).thenReturn(Optional.of(estudiante));
        when(catalogo.libro(2L)).thenReturn(Optional.of(libro));
    }

    @Test void altaPendienteGuardaLaSolicitudDelEstudiante() {
        prepararAlta();
        var resultado = servicio.apuntarse(1L, 2L);
        ArgumentCaptor<SolicitudEspera> captor = ArgumentCaptor.forClass(SolicitudEspera.class);
        verify(solicitudes).saveAndFlush(captor.capture());
        assertEquals(1L, captor.getValue().getUsuarioId());
        assertEquals(1, transacciones.confirmadas());
        assertEquals(2L, captor.getValue().getLibroId());
        assertEquals(EstadoSolicitudEspera.PENDIENTE, resultado.estado());
        assertEquals("Libro", resultado.titulo());
    }

    @Test void duplicadoSeRechazaSinGuardar() {
        prepararAlta();
        when(solicitudes.existsByLibroIdAndUsuarioIdAndEstado(2L, 1L, EstadoSolicitudEspera.PENDIENTE)).thenReturn(true);
        assertEquals("SOLICITUD_DUPLICADA", assertThrows(SolicitudEsperaRechazadaException.class, () -> servicio.apuntarse(1L, 2L)).getCodigo());
        verify(solicitudes, never()).saveAndFlush(any());
        verify(ejemplares, never()).hayLibres(any());
    }

    @Test void ejemplarDisponibleImpideApuntarse() {
        prepararAlta();
        when(ejemplares.hayLibres(2L)).thenReturn(true);
        assertEquals("EJEMPLARES_DISPONIBLES", assertThrows(SolicitudEsperaRechazadaException.class, () -> servicio.apuntarse(1L, 2L)).getCodigo());
        verify(solicitudes, never()).saveAndFlush(any());
    }

    @Test void estudianteInactivoNoPuedeApuntarse() {
        estudiante = new EstadoUsuario(1L, false, "STUDENT");
        when(usuarios.estado(1L)).thenReturn(Optional.of(estudiante));
        when(catalogo.libro(2L)).thenReturn(Optional.of(libro));
        assertEquals("ESTUDIANTE_INACTIVO", assertThrows(SolicitudEsperaRechazadaException.class, () -> servicio.apuntarse(1L, 2L)).getCodigo());
        verify(solicitudes, never()).saveAndFlush(any());
        assertEquals(1, transacciones.revertidas());
    }

    @Test void usuarioDesconocidoORechazoDeUsuariosNoAbreLaTransaccion() {
        when(usuarios.estado(1L)).thenReturn(Optional.empty());
        assertThrows(UsuarioNoValidoException.class, () -> servicio.apuntarse(1L, 2L));
        when(usuarios.estado(1L)).thenThrow(new ServicioNoDisponibleException("usuarios", null));
        assertThrows(ServicioNoDisponibleException.class, () -> servicio.apuntarse(1L, 2L));
        verifyNoInteractions(solicitudes, catalogo, ejemplares);
        assertEquals(0, transacciones.confirmadas() + transacciones.revertidas());
    }

    @Test void libroInexistenteRetiradoOCatalogoCaidoNoAbreLaTransaccion() {
        when(usuarios.estado(1L)).thenReturn(Optional.of(estudiante));
        when(catalogo.libro(2L)).thenReturn(Optional.empty(),
            Optional.of(new LibroResumen(2L, "Libro", "Autor", null, true)));
        assertThrows(LibroNoEncontradoException.class, () -> servicio.apuntarse(1L, 2L));
        assertThrows(LibroNoEncontradoException.class, () -> servicio.apuntarse(1L, 2L));
        when(catalogo.libro(2L)).thenThrow(new ServicioNoDisponibleException("catálogo", null));
        assertThrows(ServicioNoDisponibleException.class, () -> servicio.apuntarse(1L, 2L));
        verifyNoInteractions(solicitudes, ejemplares);
        assertEquals(0, transacciones.confirmadas() + transacciones.revertidas());
    }

    @Test void libroRetiradoTrasConsultarCatalogoSeRechazaDentroDeLaTransaccion() {
        prepararAlta();
        when(ejemplares.existsByLibroIdAndLibroRetiradoTrue(2L)).thenReturn(true);
        assertThrows(LibroNoEncontradoException.class, () -> servicio.apuntarse(1L, 2L));
        verify(solicitudes, never()).saveAndFlush(any());
        assertEquals(1, transacciones.revertidas());
    }

    @Test void misSolicitudesSalenSinTituloSiCatalogoNoResponde() {
        SolicitudEspera solicitud = new SolicitudEspera(2L, estudiante.id());
        when(solicitudes.findByUsuarioIdOrderByFechaSolicitudAscIdAsc(1L)).thenReturn(List.of(solicitud));
        when(catalogo.titulos(List.of(2L))).thenReturn(new CatalogoRemoto.Titulos(Map.of(2L, "Libro"), true),
            new CatalogoRemoto.Titulos(Map.of(), false));
        assertEquals("Libro", servicio.misSolicitudes(1L).getFirst().titulo());
        assertNull(servicio.misSolicitudes(1L).getFirst().titulo());
    }

    @Test void cancelarCambiaUnaSolicitudPropiaPendiente() {
        SolicitudEspera solicitud = new SolicitudEspera(2L, estudiante.id());
        when(solicitudes.findByIdAndUsuarioId(3L, 1L)).thenReturn(Optional.of(solicitud));
        when(catalogo.titulos(List.of(2L))).thenReturn(new CatalogoRemoto.Titulos(Map.of(), false));
        assertEquals(EstadoSolicitudEspera.CANCELADA, servicio.cancelar(1L, 3L).estado());
        assertEquals(EstadoSolicitudEspera.CANCELADA, solicitud.getEstado());
    }

    @Test void cancelarInexistenteOAjenaNoLaModifica() {
        SolicitudEspera ajena = new SolicitudEspera(2L, estudiante.id());
        when(solicitudes.findByIdAndUsuarioId(3L, 9L)).thenReturn(Optional.empty());
        assertThrows(SolicitudEsperaNoEncontradaException.class, () -> servicio.cancelar(9L, 3L));
        assertEquals(EstadoSolicitudEspera.PENDIENTE, ajena.getEstado());
        verify(solicitudes, never()).saveAndFlush(any());
    }

    @Test void cancelarAsignadaNoCambiaElEstado() {
        SolicitudEspera solicitud = new SolicitudEspera(2L, estudiante.id());
        solicitud.asignar();
        when(solicitudes.findByIdAndUsuarioId(3L, 1L)).thenReturn(Optional.of(solicitud));
        assertEquals("SOLICITUD_ASIGNADA", assertThrows(SolicitudEsperaRechazadaException.class, () -> servicio.cancelar(1L, 3L)).getCodigo());
        assertEquals(EstadoSolicitudEspera.ASIGNADA, solicitud.getEstado());
    }
}
