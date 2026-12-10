package com.biblioteca.catalogo;

import com.biblioteca.catalogo.circulacion.CirculacionRemota;
import com.biblioteca.catalogo.circulacion.EstadoCirculacion;
import com.biblioteca.catalogo.circulacion.ServicioNoDisponibleException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EjemplarGestionServiceUnitTests {
    @Mock LibroRepository libros;
    @Mock EjemplarRepository ejemplares;
    @Mock CirculacionRemota circulacion;

    private LibroRequest datos(String isbn) {
        return new LibroRequest(isbn, "Titulo", "Autor", null, null, 2020, null, null);
    }
    private Libro libro() {
        Libro l = new Libro(null, "Anterior", "Autor", null, null, 2020);
        ReflectionTestUtils.setField(l, "id", 1L); return l;
    }
    private Ejemplar ejemplar(Libro libro) {
        Ejemplar e = new Ejemplar(libro, "E1"); ReflectionTestUtils.setField(e, "id", 2L); return e;
    }

    private EjemplarGestionService gestion() {
        return new EjemplarGestionService(libros, ejemplares, circulacion);
    }

    private static EstadoCirculacion confirmado(String estado, long version) {
        return new EstadoCirculacion(2L, 1L, true, estado, version);
    }

    @Test void crearEjemplarAsociaLibroYEstadoYLoDaDeAltaEnCirculacion() {
        Libro l = libro(); when(libros.findById(1L)).thenReturn(Optional.of(l));
        when(ejemplares.saveAndFlush(any(Ejemplar.class))).thenAnswer(i -> {
            ReflectionTestUtils.setField((Object) i.getArgument(0), "id", 2L); return i.getArgument(0); });
        when(circulacion.actualizarEjemplar(2L, 1L, true, "DISPONIBLE", "E1")).thenReturn(confirmado("DISPONIBLE", 0));
        var r = gestion().crear(1L, new EjemplarRequest("E1", EstadoEjemplar.DISPONIBLE));
        ArgumentCaptor<Ejemplar> captor = ArgumentCaptor.forClass(Ejemplar.class);
        verify(ejemplares).saveAndFlush(captor.capture());
        assertSame(l, captor.getValue().getLibro()); assertTrue(captor.getValue().isPrestable());
        assertEquals(2L, r.id());
    }

    @Test void siCirculacionNoRespondeElAltaFallaParaRevertirse() {
        Libro l = libro(); when(libros.findById(1L)).thenReturn(Optional.of(l));
        when(ejemplares.saveAndFlush(any(Ejemplar.class))).thenAnswer(i -> {
            ReflectionTestUtils.setField((Object) i.getArgument(0), "id", 2L); return i.getArgument(0); });
        when(circulacion.actualizarEjemplar(2L, 1L, true, "DISPONIBLE", "E1"))
            .thenThrow(new ServicioNoDisponibleException("préstamos", null));
        assertThrows(ServicioNoDisponibleException.class,
            () -> gestion().crear(1L, new EjemplarRequest("E1", EstadoEjemplar.DISPONIBLE)));
    }

    @Test void editarConPrestamoActivoSeRechazaSinTocarLaFicha() {
        Ejemplar e = ejemplar(libro());
        when(ejemplares.findByIdAndLibroId(2L, 1L)).thenReturn(Optional.of(e));
        when(circulacion.actualizarEjemplar(2L, 1L, true, "DISPONIBLE", "CAMBIADO"))
            .thenThrow(new EjemplarConPrestamoActivoException("Préstamo activo"));
        assertThrows(EjemplarConPrestamoActivoException.class,
            () -> gestion().editar(1L, 2L, new EjemplarRequest("CAMBIADO", EstadoEjemplar.DISPONIBLE)));
        assertEquals("E1", e.getCodigo()); assertTrue(e.isActivo());
        verify(ejemplares, never()).saveAndFlush(any());
    }

    @Test void editarAplicaElEstadoQueConfirmaCirculacion() {
        Ejemplar e = ejemplar(libro());
        when(ejemplares.findByIdAndLibroId(2L, 1L)).thenReturn(Optional.of(e));
        when(ejemplares.findByCodigo("E1")).thenReturn(Optional.of(e));
        when(ejemplares.saveAndFlush(e)).thenReturn(e);
        when(circulacion.actualizarEjemplar(2L, 1L, true, "PRESTADO", "E1")).thenReturn(confirmado("PRESTADO", 3));
        var r = gestion().editar(1L, 2L, new EjemplarRequest("E1", EstadoEjemplar.PRESTADO));
        assertEquals(EstadoEjemplar.PRESTADO, e.getEstado());
        assertEquals(3, e.getVersionCirculacion());
        assertEquals(EstadoEjemplar.PRESTADO, r.estado());
    }

    @Test void retirarEjemplarMarcadoPrestadoSeRechazaSinLlamarACirculacion() {
        Ejemplar e = ejemplar(libro());
        e.aplicarCirculacion("PRESTADO", 1);
        when(ejemplares.findByIdAndLibroId(2L, 1L)).thenReturn(Optional.of(e));
        assertThrows(EjemplarConPrestamoActivoException.class, () -> gestion().retirar(1L, 2L));
        assertTrue(e.isActivo());
        verifyNoInteractions(circulacion);
    }

    @Test void retirarEjemplarLibreAvisaACirculacionYEsIdempotente() {
        Ejemplar e = ejemplar(libro());
        when(ejemplares.findByIdAndLibroId(2L, 1L)).thenReturn(Optional.of(e));
        gestion().retirar(1L, 2L);
        gestion().retirar(1L, 2L);
        assertFalse(e.isActivo());
        verify(circulacion, times(1)).actualizarEjemplar(2L, 1L, false, null, "E1");
    }

    @Test void listarUsaLaReplicaDelEstado() {
        Ejemplar libre = ejemplar(libro());
        Ejemplar prestado = new Ejemplar(libro(), "E2");
        prestado.aplicarCirculacion("PRESTADO", 4);
        when(libros.existsById(1L)).thenReturn(true);
        when(ejemplares.findByLibroIdOrderByIdAsc(1L)).thenReturn(List.of(libre, prestado));
        var r = gestion().listar(1L);
        assertEquals(2, r.total()); assertEquals(1, r.disponibles());
        assertEquals(EstadoEjemplar.PRESTADO, r.ejemplares().get(1).estado());
    }

}
