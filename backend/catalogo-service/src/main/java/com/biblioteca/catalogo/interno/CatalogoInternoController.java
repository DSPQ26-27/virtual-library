package com.biblioteca.catalogo.interno;

import com.biblioteca.catalogo.LibroRepository;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * API interna de Catálogo (§6.2, protegida con X-Internal-Token):
 * <ul>
 *   <li>{@code PUT /internal/ejemplares/estado} [{ejemplarId, estado, version}]: réplica del outbox.</li>
 *   <li>{@code GET /internal/libros/{id}/resumen} y {@code POST /internal/libros/resumen} {ids}: títulos.</li>
 * </ul>
 */
@Hidden
@Validated
@RestController
public class CatalogoInternoController {

    private final ReplicaEstadoService replica;
    private final LibroRepository libros;

    public CatalogoInternoController(ReplicaEstadoService replica, LibroRepository libros) {
        this.replica = replica;
        this.libros = libros;
    }

    /**
     * {@code PUT /internal/ejemplares/estado}: aplica los avisos del outbox de Préstamos a la réplica de estados.
     */
    @PutMapping("/internal/ejemplares/estado")
    public Map<String, Integer> actualizarEstados(
            @RequestBody @NotNull @Size(max = 5000) List<@Valid @NotNull EstadoEjemplarAviso> avisos) {
        return Map.of("aplicados", replica.aplicar(avisos));
    }

    /** {@code GET /internal/libros/{id}/resumen}: título y si está retirado; 404 si no existe. */
    @GetMapping("/internal/libros/{id}/resumen")
    @Transactional(readOnly = true)
    public ResponseEntity<LibroResumen> resumen(@PathVariable long id) {
        return libros.findResumenes(List.of(id)).stream().findFirst()
            .map(ResponseEntity::ok)
            .orElseThrow(com.biblioteca.catalogo.LibroNoEncontradoException::new);
    }

    /** Solo los libros que existen, ordenados por id y sin duplicados (también los retirados). */
    @PostMapping("/internal/libros/resumen")
    @Transactional(readOnly = true)
    public List<LibroResumen> resumenes(@RequestBody @Valid IdsRequest peticion) {
        if (peticion.ids().isEmpty()) return List.of();
        return libros.findResumenes(new LinkedHashSet<>(peticion.ids()));
    }
}
