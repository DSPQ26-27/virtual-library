package com.biblioteca.prestamos.prestamo;

import com.biblioteca.comun.seguridad.UsuarioAutenticado;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Préstamos (US07). Solo STUDENT puede pedirlos (lo exige SecurityConfig). */
@Tag(name = "Préstamos", description = "Préstamos, devoluciones y renovaciones de estudiantes")
@RestController
@RequestMapping("/api/prestamos")
public class PrestamoController {

    private final PrestamoService prestamos;

    public PrestamoController(PrestamoService prestamos) {
        this.prestamos = prestamos;
    }

    /** {@code GET /api/prestamos/mios}: préstamos activos e historial del estudiante. */
    @Operation(summary = "Consultar mis préstamos",
        description = "Devuelve los préstamos activos y el historial del estudiante de la sesión autenticada.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Préstamos propios"),
        @ApiResponse(responseCode = "401", description = "Sin sesión"),
        @ApiResponse(responseCode = "403", description = "No es estudiante")
    })
    @GetMapping("/mios")
    public MisPrestamosResponse misPrestamos(
            @Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado usuario) {
        return prestamos.misPrestamos(usuario.getId());
    }

    /**
     * {@code POST /api/prestamos}: el estudiante pide un libro y se le asigna una copia libre con los
     * días de la configuración vigente. Responde 201; 409 si tiene vencidos, ha llegado al máximo de
     * préstamos o no quedan copias; 404 si el libro no existe o está retirado.
     */
    @Operation(summary = "Pedir un préstamo",
        description = "El estudiante de la sesión pide un libro y se le asigna automáticamente "
            + "un ejemplar disponible con vencimiento a 30 días. Requiere el token CSRF en X-CSRF-TOKEN.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Préstamo creado"),
        @ApiResponse(responseCode = "400", description = "Datos no válidos"),
        @ApiResponse(responseCode = "401", description = "Sin sesión"),
        @ApiResponse(responseCode = "403", description = "No es estudiante o falta el token CSRF"),
        @ApiResponse(responseCode = "404", description = "El libro no existe o está retirado"),
        @ApiResponse(responseCode = "409", description = "Préstamos vencidos, límite de 5 o sin ejemplares disponibles")
    })
    @PostMapping
    public ResponseEntity<PrestamoResponse> prestar(
            @Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado usuario,
            @Valid @RequestBody PrestamoRequest datos) {
        PrestamoResponse prestamo = prestamos.prestar(usuario.getId(), datos.libroId());
        return ResponseEntity.status(HttpStatus.CREATED).body(prestamo);
    }

    /**
     * {@code POST /api/prestamos/{id}/devolucion}: devuelve un préstamo propio. Si hay cola de espera, la
     * copia se asigna al siguiente estudiante. 404 si no existe o es ajeno; 409 si ya estaba devuelto.
     */
    @Operation(summary = "Devolver un préstamo propio",
        description = "El estudiante autenticado devuelve un préstamo activo de su sesión. "
            + "Requiere autenticación por sesión y token CSRF en X-CSRF-TOKEN.",
        parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true,
            description = "Token obtenido de GET /api/auth/csrf para la sesión autenticada"))
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Devolución registrada"),
        @ApiResponse(responseCode = "401", description = "Sin sesión"),
        @ApiResponse(responseCode = "403", description = "No es estudiante o el token CSRF es inválido"),
        @ApiResponse(responseCode = "404", description = "Préstamo inexistente o ajeno"),
        @ApiResponse(responseCode = "409", description = "Préstamo ya devuelto")
    })
    @PostMapping("/{id}/devolucion")
    public ResponseEntity<DevolucionResponse> devolver(
            @Parameter(description = "Identificador del préstamo", required = true) @PathVariable Long id,
            @Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado usuario) {
        return ResponseEntity.ok(prestamos.devolver(usuario.getId(), id));
    }

    /**
     * {@code POST /api/prestamos/{id}/renovacion}: amplía el vencimiento con los días vigentes, hasta el
     * máximo de renovaciones configurado. 409 si está vencido o devuelto, se superaría el límite, el
     * estudiante está bloqueado o hay lista de espera sin copias libres.
     */
    @Operation(summary = "Renovar un préstamo propio",
        description = "Amplía 30 días el vencimiento actual, hasta 2 veces. Solo permite préstamos propios, "
            + "activos y no vencidos de estudiantes sin bloqueo. Rechaza la renovación si hay solicitudes "
            + "pendientes del libro y no quedan ejemplares libres. No requiere cuerpo. "
            + "Requiere sesión de estudiante y token CSRF en X-CSRF-TOKEN.",
        parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true,
            description = "Token obtenido de GET /api/auth/csrf para la sesión autenticada"))
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Renovación registrada con contador y nuevo vencimiento"),
        @ApiResponse(responseCode = "401", description = "Sin sesión"),
        @ApiResponse(responseCode = "403", description = "No es estudiante o el token CSRF es inválido"),
        @ApiResponse(responseCode = "404", description = "Préstamo inexistente o ajeno"),
        @ApiResponse(responseCode = "409", description = "Préstamo devuelto, cancelado, vencido, límite de 2 renovaciones, "
            + "estudiante bloqueado o lista de espera sin ejemplares libres")
    })
    @PostMapping("/{id}/renovacion")
    public RenovacionResponse renovar(
            @Parameter(description = "Identificador del préstamo", required = true) @PathVariable Long id,
            @Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado usuario) {
        return prestamos.renovar(usuario.getId(), id);
    }
}
