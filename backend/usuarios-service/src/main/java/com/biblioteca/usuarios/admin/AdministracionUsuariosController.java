package com.biblioteca.usuarios.admin;

import com.biblioteca.comun.seguridad.UsuarioAutenticado;
import com.biblioteca.usuarios.admin.AdministracionUsuariosService.Cuenta;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Administración de usuarios (US17), en {@code /api/usuarios/admin}. Solo ADMIN; las escrituras
 * necesitan el token CSRF en X-CSRF-TOKEN.
 */
@RestController
@RequestMapping("/api/usuarios/admin")
@Tag(name = "Administración de usuarios", description = "US17: solo ADMIN; escrituras con cookie y token CSRF en X-CSRF-TOKEN")
@ApiResponses({@ApiResponse(responseCode = "401", description = "Sin autenticación"),
    @ApiResponse(responseCode = "403", description = "Sin permisos o CSRF inválido"),
    @ApiResponse(responseCode = "400", description = "Datos o paginación no válidos")})
public class AdministracionUsuariosController {
    public record CambioEstado(@NotNull Boolean activo) {}
    public record CambioRol(@NotBlank @Schema(allowableValues = {"STUDENT", "LIBRARIAN", "ADMIN"}) String rol) {}
    public record PaginaUsuarios(List<Cuenta> content, int page, int size, long totalElements, int totalPages) {}
    private final AdministracionUsuariosService usuarios;
    public AdministracionUsuariosController(AdministracionUsuariosService usuarios) { this.usuarios = usuarios; }

    /** {@code GET /api/usuarios/admin?q=&page=&size=}: busca usuarios por nombre o correo, paginado. */
    @GetMapping
    @Operation(summary = "Listar y buscar usuarios", description = "Busca por nombre o correo sin distinguir mayúsculas; ordena por nombre e id. Página desde 0 y tamaño de 1 a 100.")
    public PaginaUsuarios listar(@Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado admin,
            @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        var resultado = usuarios.listar(admin.getId(), q, page, size);
        return new PaginaUsuarios(resultado.getContent(), resultado.getNumber(), resultado.getSize(),
            resultado.getTotalElements(), resultado.getTotalPages());
    }

    /**
     * {@code PATCH /api/usuarios/admin/{id}/activo}: activa o desactiva una cuenta (se conserva su historial).
     * 404 si no existe; 409 si un administrador intenta desactivarse a sí mismo.
     */
    @PatchMapping("/{id}/activo")
    @Operation(summary = "Activar o desactivar una cuenta", description = "Conserva el usuario y su historial. Requiere CSRF y prohíbe desactivar la cuenta propia.")
    @ApiResponses({@ApiResponse(responseCode = "404", description = "Usuario inexistente"),
        @ApiResponse(responseCode = "409", description = "Intento de desactivación propia")})
    public Cuenta estado(@Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado admin,
            @PathVariable long id, @Valid @RequestBody CambioEstado cambio) {
        return usuarios.estado(admin.getId(), id, cambio.activo());
    }

    /**
     * {@code PATCH /api/usuarios/admin/{id}/rol}: cambia el rol (STUDENT, LIBRARIAN o ADMIN).
     * 404 si no existe; 409 si un administrador intenta quitarse su propio rol.
     */
    @PatchMapping("/{id}/rol")
    @Operation(summary = "Asignar un rol", description = "Requiere CSRF. Admite STUDENT, LIBRARIAN, ADMIN y sus equivalencias en español. Prohíbe quitarse el rol ADMIN.")
    @ApiResponses({@ApiResponse(responseCode = "404", description = "Usuario inexistente"),
        @ApiResponse(responseCode = "409", description = "Intento de retirada del rol propio")})
    public Cuenta rol(@Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado admin,
            @PathVariable long id, @Valid @RequestBody CambioRol cambio) {
        return usuarios.rol(admin.getId(), id, cambio.rol());
    }
}
