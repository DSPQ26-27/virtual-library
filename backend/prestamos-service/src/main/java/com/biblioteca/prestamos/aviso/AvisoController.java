package com.biblioteca.prestamos.aviso;

import com.biblioteca.comun.seguridad.UsuarioAutenticado;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Avisos del estudiante (US15), en {@code /api/avisos}. Solo STUDENT; las escrituras necesitan
 * el token CSRF en X-CSRF-TOKEN.
 */
@RestController
@RequestMapping("/api/avisos")
@Tag(name = "Avisos", description = "US15: avisos propios del estudiante autenticado mediante cookie JWT")
@ApiResponses({@ApiResponse(responseCode = "401", description = "Sin autenticación válida",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(responseCode = "403", description = "No es estudiante o falta un token CSRF válido",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))})
public class AvisoController {
    private final AvisoService avisos;
    public AvisoController(AvisoService avisos) { this.avisos = avisos; }

    /** {@code GET /api/avisos}: avisos propios, leídos y no leídos (lista vacía si no hay). */
    @GetMapping(produces = "application/json")
    @Operation(summary = "Consultar mis avisos", description = "Solo los del estudiante de la sesión, leídos y no leídos, ordenados por fecha e id descendentes. Sin resultados devuelve [].")
    @ApiResponse(responseCode = "200", description = "Avisos propios, o lista vacía")
    public List<AvisoResponse> listar(@Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado usuario) {
        return avisos.listar(usuario.getId()).stream().map(AvisoResponse::de).toList();
    }

    /**
     * {@code PATCH /api/avisos/{id}/leido}: marca un aviso propio como leído.
     * Responde 204; 404 si no existe o es de otro estudiante; 400 si el id no es numérico.
     */
    @PatchMapping("/{id}/leido")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Marcar un aviso propio como leído", description = "Idempotente. Un aviso ajeno o inexistente devuelve el mismo 404.",
        parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true, description = "Token de GET /api/auth/csrf", schema = @Schema(type = "string")))
    @ApiResponses({@ApiResponse(responseCode = "204", description = "Aviso marcado como leído, sin cuerpo"),
        @ApiResponse(responseCode = "400", description = "Id no numérico",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "404", description = "Aviso no encontrado para este estudiante",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))})
    public void marcarLeido(@Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado usuario, @PathVariable long id) {
        avisos.marcarLeido(usuario.getId(), id);
    }

    /** {@code PATCH /api/avisos/leidos}: marca como leídos todos los avisos propios (204). */
    @PatchMapping("/leidos")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Marcar todos mis avisos como leídos", description = "Idempotente, también sin avisos pendientes. No afecta a otros estudiantes.",
        parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true, description = "Token de GET /api/auth/csrf", schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "204", description = "Avisos propios marcados como leídos, sin cuerpo")
    public void marcarTodosLeidos(@Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado usuario) {
        avisos.marcarTodosLeidos(usuario.getId());
    }
}
