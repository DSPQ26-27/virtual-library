package com.biblioteca.importacion;

import com.biblioteca.comun.seguridad.UsuarioAutenticado;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Importación del catálogo de Open Library: solo bibliotecarios y administradores. */
@Tag(name = "Importaciones", description = "Importación masiva del catálogo por lotes")
@RestController
@RequestMapping("/api/importaciones")
public class ImportacionController {

    private final ImportacionService servicio;

    public ImportacionController(ImportacionService servicio) {
        this.servicio = servicio;
    }

    /**
     * {@code POST /api/importaciones}: lanza una importación en segundo plano. Responde 202 con su id
     * (su estado se consulta con GET); 409 si ya hay una en curso.
     */
    @Operation(summary = "Lanza una importación del catálogo en segundo plano")
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true,
        description = "Token de la cookie XSRF-TOKEN")
    @ApiResponse(responseCode = "202", description = "Importación registrada; consulta su estado con GET")
    @ApiResponse(responseCode = "409", description = "Ya hay una importación en curso")
    @PostMapping
    public ResponseEntity<ImportacionResponse> lanzar(@AuthenticationPrincipal UsuarioAutenticado usuario) {
        ImportacionResponse importacion = servicio.lanzar(ModoImportacion.MANUAL, usuario == null ? null : usuario.getId());
        return ResponseEntity.accepted().location(URI.create("/api/importaciones/" + importacion.id())).body(importacion);
    }

    /** {@code GET /api/importaciones}: las últimas 20 importaciones. */
    @Operation(summary = "Últimas 20 importaciones")
    @GetMapping
    public List<ImportacionResponse> recientes() {
        return servicio.recientes();
    }

    /** {@code GET /api/importaciones/{id}}: estado y progreso de una importación; 404 si no existe. */
    @Operation(summary = "Estado y progreso de una importación")
    @ApiResponse(responseCode = "404", description = "La importación no existe")
    @GetMapping("/{id}")
    public ImportacionResponse consultar(@PathVariable long id) {
        return servicio.consultar(id);
    }
}
