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
class LibroServiceUnitTests {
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

    @Test void busquedaLimitaPaginaYOrdenaSinConsultarDisponibilidadVacia() {
        when(libros.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());
        new LibroService(libros, ejemplares).buscar(null, null, VistaCatalogo.values()[0], PageRequest.of(0, 500, Sort.by("noPermitido")));
        ArgumentCaptor<Pageable> pagina = ArgumentCaptor.forClass(Pageable.class);
        verify(libros).findAll(any(Specification.class), pagina.capture());
        assertEquals(100, pagina.getValue().getPageSize());
        assertEquals(Sort.by("titulo").and(Sort.by("id")), pagina.getValue().getSort());
        verifyNoInteractions(ejemplares);
    }
}
