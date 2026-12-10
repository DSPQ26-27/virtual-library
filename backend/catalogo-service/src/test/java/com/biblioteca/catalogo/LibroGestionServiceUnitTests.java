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
class LibroGestionServiceUnitTests {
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

    @Test void crearNormalizaIsbnParaDetectarDuplicadosYGuardaDatos() {
        when(libros.findIdsByIsbnNormalizado("123456789X")).thenReturn(List.of());
        when(libros.saveAndFlush(any(Libro.class))).thenAnswer(i -> i.getArgument(0));
        var r = new LibroGestionService(libros, circulacion).crear(datos("123-456 789x"));
        ArgumentCaptor<Libro> captor = ArgumentCaptor.forClass(Libro.class);
        verify(libros).saveAndFlush(captor.capture());
        assertEquals("Titulo", captor.getValue().getTitulo());
        assertEquals("Titulo", r.titulo());
        assertEquals("MANUAL", captor.getValue().getOrigen());
    }

    @Test void isbnDeOtroLibroSeRechazaSinGuardar() {
        when(libros.findIdsByIsbnNormalizado("123456789X")).thenReturn(List.of(9L));
        assertThrows(IsbnDuplicadoException.class, () -> new LibroGestionService(libros, circulacion).crear(datos("123-456 789x")));
        verify(libros, never()).saveAndFlush(any());
    }

    @Test void editarPermiteIsbnPropioYActualizaDatos() {
        Libro l = libro();
        when(libros.findById(1L)).thenReturn(Optional.of(l));
        when(libros.findIdsByIsbnNormalizado("123456789X")).thenReturn(List.of(1L));
        when(libros.saveAndFlush(l)).thenReturn(l);
        new LibroGestionService(libros, circulacion).editar(1L, datos("123-456 789x"));
        assertEquals("Titulo", l.getTitulo());
        verify(libros).saveAndFlush(l);
    }

    @Test void retirarLibroEsLogicoEIdempotente() {
        Libro l = libro(); when(libros.findById(1L)).thenReturn(Optional.of(l));
        var servicio = new LibroGestionService(libros, circulacion);
        servicio.retirar(1L); var fecha = l.getFechaRetirada(); servicio.retirar(1L);
        assertTrue(l.isRetirado()); assertNotNull(fecha); assertEquals(fecha, l.getFechaRetirada());
        verify(libros, never()).delete(any(Libro.class));
        verify(circulacion, times(2)).retirarLibro(1L);
    }

    private EjemplarGestionService gestion() {
        return new EjemplarGestionService(libros, ejemplares, circulacion);
    }

    private static EstadoCirculacion confirmado(String estado, long version) {
        return new EstadoCirculacion(2L, 1L, true, estado, version);
    }

}
