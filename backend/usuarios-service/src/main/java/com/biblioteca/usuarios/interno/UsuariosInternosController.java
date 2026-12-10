package com.biblioteca.usuarios.interno;

import com.biblioteca.usuarios.usuario.UsuarioRepository;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API interna para otros servicios (Préstamos). Solo accesible con la cabecera X-Internal-Token
 * (InternalTokenFilter, rol INTERNAL) y bloqueada desde fuera por el Gateway.
 */
@Hidden
@RestController
@RequestMapping("/internal/usuarios")
public class UsuariosInternosController {

    /** Máximo de ids por lote: una cola de espera nunca se acerca a esta cifra. */
    public static final int MAX_IDS = 1000;

    private final UsuarioRepository usuarios;

    public UsuariosInternosController(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    /** {@code GET /internal/usuarios/{id}/estado}: si la cuenta está activa y su rol; 404 si no existe. */
    @GetMapping("/{id}/estado")
    @Transactional(readOnly = true)
    public EstadoUsuario estado(@PathVariable long id) {
        return usuarios.findById(id).map(EstadoUsuario::de).orElseThrow(UsuarioNoEncontradoException::new);
    }

    /** Estados de varios usuarios en una sola llamada; los ids que no existen no aparecen en la respuesta. */
    @PostMapping("/estado")
    @Transactional(readOnly = true)
    public List<EstadoUsuario> estados(@Valid @RequestBody IdsRequest peticion) {
        var ids = new LinkedHashSet<>(peticion.ids());
        if (ids.isEmpty()) {
            return List.of();
        }
        return usuarios.findAllById(ids).stream()
            .map(EstadoUsuario::de)
            .sorted(Comparator.comparingLong(EstadoUsuario::id))
            .toList();
    }

    /** US13: nombres y correos del lote solicitado, incluidos usuarios inactivos para conservar el historial. */
    @PostMapping("/resumen")
    @Transactional(readOnly = true)
    public List<UsuarioResumen> resumenes(@Valid @RequestBody IdsRequest peticion) {
        var ids = new LinkedHashSet<>(peticion.ids());
        if (ids.isEmpty()) return List.of();
        return usuarios.findAllById(ids).stream().map(UsuarioResumen::de)
            .sorted(Comparator.comparingLong(UsuarioResumen::id)).toList();
    }
}
