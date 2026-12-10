package com.biblioteca.prestamos.configuracion;

import com.biblioteca.comun.seguridad.UsuarioAutenticado;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * US18 (#154): consultar y modificar las reglas de préstamo. Solo ADMIN (regla {@code /api/admin/**} de
 * SecurityConfig); la modificación además necesita el token CSRF en X-CSRF-TOKEN.
 */
@RestController
@RequestMapping("/api/admin/configuracion-prestamos")
@Tag(name = "Configuración de préstamos",
    description = "US18: reglas de préstamo vigentes (duración, máximo de préstamos activos y renovaciones). Solo administradores.")
@ApiResponses({
    @ApiResponse(responseCode = "401", description = "Sin autenticación"),
    @ApiResponse(responseCode = "403", description = "El usuario no es administrador o el token CSRF no es válido")
})
public class ConfiguracionPrestamosController {

    /** Nuevas reglas enviadas por el administrador. Los límites evitan valores incoherentes. */
    public record ConfiguracionRequest(
        @Schema(description = "Días que dura un préstamo (y que añade cada renovación)", example = "30",
            minimum = "1", maximum = "365")
        @NotNull(message = "Indica los días de préstamo.")
        @Min(value = 1, message = "Debe ser al menos 1 día.")
        @Max(value = 365, message = "No puede superar los 365 días.")
        Integer diasPrestamo,

        @Schema(description = "Préstamos activos que puede tener a la vez un estudiante", example = "5",
            minimum = "1", maximum = "20")
        @NotNull(message = "Indica el máximo de préstamos activos.")
        @Min(value = 1, message = "Debe permitir al menos 1 préstamo activo.")
        @Max(value = 20, message = "No puede superar los 20 préstamos activos.")
        Integer maxPrestamosActivos,

        @Schema(description = "Renovaciones permitidas por préstamo; 0 significa que no se puede renovar",
            example = "2", minimum = "0", maximum = "10")
        @NotNull(message = "Indica el máximo de renovaciones.")
        @Min(value = 0, message = "No puede ser negativo.")
        @Max(value = 10, message = "No puede superar las 10 renovaciones.")
        Integer maxRenovaciones) {}

    /** Configuración vigente con quién y cuándo la cambió (vacío si son los valores iniciales). */
    public record ConfiguracionResponse(int diasPrestamo, int maxPrestamosActivos, int maxRenovaciones,
                                        Long actualizadoPorId, String actualizadoPorNombre,
                                        LocalDateTime actualizadoEn) {
        static ConfiguracionResponse de(ConfiguracionPrestamos c) {
            return new ConfiguracionResponse(c.getDiasPrestamo(), c.getMaxPrestamosActivos(),
                c.getMaxRenovaciones(), c.getActualizadoPorId(), c.getActualizadoPorNombre(), c.getActualizadoEn());
        }
    }

    private final ConfiguracionPrestamosService configuracion;

    public ConfiguracionPrestamosController(ConfiguracionPrestamosService configuracion) {
        this.configuracion = configuracion;
    }

    /** {@code GET /api/admin/configuracion-prestamos}: reglas vigentes y quién y cuándo las cambió. */
    @GetMapping
    @Operation(summary = "Consultar la configuración vigente",
        description = "Devuelve las reglas de préstamo en vigor y quién y cuándo las cambió por última vez. "
            + "Inicialmente: 30 días, 5 préstamos activos y 2 renovaciones.")
    @ApiResponse(responseCode = "200", description = "Configuración vigente")
    public ConfiguracionResponse consultar() {
        return ConfiguracionResponse.de(configuracion.vigente());
    }

    /**
     * {@code PUT /api/admin/configuracion-prestamos}: sustituye las tres reglas y guarda el administrador
     * y la fecha. Responde 200 con la nueva configuración o 400 si algún valor falta o está fuera de límites.
     */
    @PutMapping
    @Operation(summary = "Modificar la configuración",
        description = "Sustituye las tres reglas y registra al administrador autenticado y la fecha del cambio. "
            + "Días entre 1 y 365, préstamos activos entre 1 y 20 y renovaciones entre 0 y 10. "
            + "Requiere el token CSRF en X-CSRF-TOKEN.",
        parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true,
            description = "Token obtenido de GET /api/auth/csrf para la sesión autenticada"))
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Configuración modificada"),
        @ApiResponse(responseCode = "400", description = "Valores ausentes, no numéricos o fuera de los límites")
    })
    public ConfiguracionResponse modificar(
            @Parameter(hidden = true) @AuthenticationPrincipal UsuarioAutenticado administrador,
            @Valid @RequestBody ConfiguracionRequest datos) {
        return ConfiguracionResponse.de(configuracion.actualizar(datos.diasPrestamo(),
            datos.maxPrestamosActivos(), datos.maxRenovaciones(), administrador.getId(), administrador.getNombre()));
    }
}
