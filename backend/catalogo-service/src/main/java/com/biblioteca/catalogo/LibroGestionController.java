package com.biblioteca.catalogo;

import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Gestión del catálogo (#51). Solo LIBRARIAN y ADMIN pueden crear, editar y retirar
 * (lo exige SecurityConfig para los métodos distintos de GET en {@code /api/libros/**}).
 */
@RestController
@RequestMapping("/api/libros")
public class LibroGestionController {

    private final LibroGestionService gestion;

    public LibroGestionController(LibroGestionService gestion) {
        this.gestion = gestion;
    }

    /** {@code GET /api/libros/{id}}: ficha completa del libro; 404 si no existe. */
    @GetMapping("/{id}")
    public LibroDetalleResponse obtener(@PathVariable Long id) {
        return gestion.obtener(id);
    }

    /**
     * {@code POST /api/libros}: crea un libro (201); 400 si los datos no son válidos; 409 si el ISBN ya existe.
     */
    @PostMapping
    public ResponseEntity<LibroDetalleResponse> crear(@Valid @RequestBody LibroRequest datos) {
        LibroDetalleResponse creado = gestion.crear(datos);
        return ResponseEntity.created(URI.create("/api/libros/" + creado.id())).body(creado);
    }

    /**
     * {@code PUT /api/libros/{id}}: modifica los datos del libro; 404 si no existe; 409 si el ISBN ya existe.
     */
    @PutMapping("/{id}")
    public LibroDetalleResponse editar(@PathVariable Long id, @Valid @RequestBody LibroRequest datos) {
        return gestion.editar(id, datos);
    }

    /** Retirada lógica: el libro no se borra, deja de aparecer en el catálogo. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> retirar(@PathVariable Long id) {
        gestion.retirar(id);
        return ResponseEntity.noContent().build();
    }
}
