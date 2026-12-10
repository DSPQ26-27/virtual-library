package com.biblioteca.catalogo;

import com.biblioteca.catalogo.circulacion.CirculacionRemota;
import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Crear, editar y retirar libros del catálogo (#51). */
@Service
public class LibroGestionService {

    private final LibroRepository libros;
    private final CirculacionRemota circulacion;

    public LibroGestionService(LibroRepository libros, CirculacionRemota circulacion) {
        this.libros = libros;
        this.circulacion = circulacion;
    }

    /** Ficha completa de un libro. */
    @Transactional(readOnly = true)
    public LibroDetalleResponse obtener(Long id) {
        return LibroDetalleResponse.from(buscar(id));
    }

    /** Crea un libro comprobando que el ISBN no esté repetido. */
    @Transactional
    public LibroDetalleResponse crear(LibroRequest datos) {
        comprobarIsbnLibre(datos.isbn(), null);
        Libro libro = new Libro(datos.isbn(), datos.titulo(), datos.autor(), datos.editorial(),
            datos.categoria(), datos.anioPublicacion());
        aplicarDatos(libro, datos);            // descripción y portada
        return guardar(libro);                 // origen MANUAL y retirado false por defecto
    }

    /** Modifica un libro comprobando que el ISBN no esté repetido. */
    @Transactional
    public LibroDetalleResponse editar(Long id, LibroRequest datos) {
        Libro libro = buscar(id);
        comprobarIsbnLibre(datos.isbn(), id);  // su propio ISBN no cuenta como duplicado
        aplicarDatos(libro, datos);
        return guardar(libro);
    }

    /**
     * Retira el libro (sin borrarlo) y pide a Préstamos que deje de prestar sus copias; si no responde, 503 y no cambia nada.
     */
    @Transactional
    public void retirar(Long id) {
        buscar(id).retirar();                  // retirada lógica: sin DELETE en la base de datos
        // Sus copias dejan de prestarse y de asignarse (FIFO). Si Préstamos no responde: 503 y rollback.
        circulacion.retirarLibro(id);
    }

    // ---------- Ayudas ----------

    private Libro buscar(Long id) {
        return libros.findById(id).orElseThrow(LibroNoEncontradoException::new);
    }

    private void comprobarIsbnLibre(String isbn, Long idActual) {
        if (isbn == null) return;              // el ISBN es opcional
        String normalizado = isbn.replaceAll("[- ]", "").toUpperCase(Locale.ROOT);
        boolean usadoPorOtro = libros.findIdsByIsbnNormalizado(normalizado).stream()
            .anyMatch(id -> !id.equals(idActual));
        if (usadoPorOtro) throw new IsbnDuplicadoException();
    }

    private void aplicarDatos(Libro libro, LibroRequest datos) {
        libro.actualizarDatos(datos.isbn(), datos.titulo(), datos.autor(), datos.editorial(),
            datos.categoria(), datos.anioPublicacion(), datos.descripcion(), datos.portadaUrl());
    }

    private LibroDetalleResponse guardar(Libro libro) {
        try {
            return LibroDetalleResponse.from(libros.saveAndFlush(libro));
        } catch (DataIntegrityViolationException e) {
            throw new IsbnDuplicadoException(); // dos altas simultáneas con el mismo ISBN
        }
    }
}
