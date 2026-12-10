package com.biblioteca.prestamos.prestamo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** US13 (#138): GET público a través del Gateway; autorizado en SecurityConfig para LIBRARIAN y ADMIN. */
@RestController
@RequestMapping("/api/prestamos")
@Tag(name = "Supervisión de préstamos", description = "Consulta de préstamos para bibliotecarios y administradores")
public class SupervisionPrestamosController {
    private final SupervisionPrestamosService supervision;

    public SupervisionPrestamosController(SupervisionPrestamosService supervision) {
        this.supervision = supervision;
    }

    /**
     * {@code GET /api/prestamos}: página de préstamos filtrada por estado (ACTIVO, VENCIDO o DEVUELTO;
     * sin estado, todos), con nombre del estudiante y título. 400 si el filtro o la paginación no son válidos.
     */
    @GetMapping
    @Operation(summary = "Supervisar préstamos por estado",
        description = "Solo LIBRARIAN y ADMIN. Sin estado devuelve todos. ACTIVO excluye vencidos; "
            + "VENCIDO es un préstamo pendiente con vencimiento alcanzado; DEVUELTO es historial. "
            + "Filtra antes de paginar y desempata por id ascendente. Los datos personales y títulos "
            + "se consultan por API; si no están disponibles se devuelven null y datosIncompletos=true. "
            + "La lectura no modifica préstamos ni necesita CSRF.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Página de préstamos, también vacía o con datos incompletos"),
        @ApiResponse(responseCode = "400", description = "Filtro, paginación u ordenación no válidos"),
        @ApiResponse(responseCode = "401", description = "Sin autenticación"),
        @ApiResponse(responseCode = "403", description = "El usuario no es bibliotecario ni administrador")
    })
    public PaginaSupervisionResponse consultar(
            @Parameter(description = "Estado de consulta; omitir para todos")
            @RequestParam(required = false) EstadoSupervision estado,
            @Parameter(description = "Página desde cero", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Tamaño de página entre 1 y 100", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "fechaPrestamo o fechaDevolucion, seguidos de asc o desc", example = "fechaPrestamo,desc")
            @RequestParam(defaultValue = "fechaPrestamo,desc") String sort) {
        return supervision.consultar(estado, page, size, sort);
    }
}
