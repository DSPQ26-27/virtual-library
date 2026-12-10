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
class EjemplarUnitTests {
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

    @Test void laReplicaIgnoraVersionesAntiguas() {
        Ejemplar e = ejemplar(libro());
        assertTrue(e.aplicarCirculacion("PRESTADO", 5));
        assertFalse(e.aplicarCirculacion("DISPONIBLE", 4));
        assertEquals(EstadoEjemplar.PRESTADO, e.getEstado());
        assertTrue(e.aplicarCirculacion("DISPONIBLE", 6));
        assertEquals(6, e.getVersionCirculacion());
    }

}
