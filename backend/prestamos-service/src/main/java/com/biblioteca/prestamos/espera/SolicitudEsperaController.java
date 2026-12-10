package com.biblioteca.prestamos.espera;

import com.biblioteca.comun.seguridad.UsuarioAutenticado;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Lista de espera del estudiante (US10), en {@code /api/espera}. Solo STUDENT (regla de
 * SecurityConfig); las escrituras necesitan el token CSRF en X-CSRF-TOKEN.
 */
@RestController
@RequestMapping("/api/espera")
public class SolicitudEsperaController {

    private final SolicitudEsperaService servicio;

    public SolicitudEsperaController(SolicitudEsperaService servicio) {
        this.servicio = servicio;
    }

    /**
     * {@code POST /api/espera}: apunta al estudiante a la lista de espera de un libro sin copias libres.
     * Responde 201 con la solicitud PENDIENTE; 409 si ya está apuntado o si hay ejemplares disponibles;
     * 404 si el libro no existe o está retirado; 503 si Usuarios o Catálogo no responden.
     */
    @PostMapping
    public ResponseEntity<SolicitudEsperaResponse> apuntarse(
            @AuthenticationPrincipal UsuarioAutenticado usuario,
            @Valid @RequestBody SolicitudEsperaRequest datos) {
        SolicitudEsperaResponse solicitud = servicio.apuntarse(usuario.getId(), datos.libroId());
        return ResponseEntity.status(HttpStatus.CREATED).body(solicitud);
    }

    /** {@code GET /api/espera/mias}: solicitudes del estudiante, por orden de llegada. */
    @GetMapping("/mias")
    public List<SolicitudEsperaResponse> misSolicitudes(
            @AuthenticationPrincipal UsuarioAutenticado usuario) {
        return servicio.misSolicitudes(usuario.getId());
    }

    /**
     * {@code POST /api/espera/{id}/cancelacion}: retira una solicitud propia de la cola.
     * 404 si no existe o es de otro estudiante; 409 si ya tiene un préstamo asignado.
     */
    @PostMapping("/{id}/cancelacion")
    public SolicitudEsperaResponse cancelar(@AuthenticationPrincipal UsuarioAutenticado usuario,
            @PathVariable Long id) {
        return servicio.cancelar(usuario.getId(), id);
    }

}

