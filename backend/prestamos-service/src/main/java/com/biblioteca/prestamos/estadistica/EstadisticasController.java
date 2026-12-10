package com.biblioteca.prestamos.estadistica;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Estadísticas de la biblioteca (US16), en {@code /api/prestamos/estadisticas}. Solo LIBRARIAN y ADMIN. */
@RestController
@RequestMapping("/api/prestamos/estadisticas")
@Tag(name = "Estadísticas", description = "Estadísticas reales de la biblioteca para LIBRARIAN y ADMIN")
@ApiResponses({
    @ApiResponse(responseCode = "401", description = "Sin autenticación"),
    @ApiResponse(responseCode = "403", description = "El usuario no es bibliotecario ni administrador")
})
public class EstadisticasController {
    private final EstadisticasService estadisticas;

    public EstadisticasController(EstadisticasService estadisticas) { this.estadisticas = estadisticas; }

    /** {@code GET /api/prestamos/estadisticas/resumen}: número de préstamos activos y vencidos. */
    @GetMapping("/resumen")
    @Operation(summary = "Número de préstamos activos y vencidos",
        description = "Solo LIBRARIAN y ADMIN. Activos son pendientes dentro de plazo; vencidos son pendientes "
            + "con vencimiento alcanzado, incluido el instante exacto. Los grupos no se solapan. "
            + "Excluye devueltos y cancelados. Ambos se calculan en una única consulta agregada, "
            + "con el mismo instante de referencia. No depende de Catálogo ni modifica préstamos.")
    @ApiResponse(responseCode = "200", description = "Recuentos reales; ambos son cero si no hay pendientes")
    public ResumenEstadisticasResponse resumen() { return estadisticas.resumen(); }

    /** {@code GET /api/prestamos/estadisticas/libros-mas-prestados}: los diez libros más prestados. */
    @GetMapping("/libros-mas-prestados")
    @Operation(summary = "Los diez libros más prestados",
        description = "Solo LIBRARIAN y ADMIN. Ranking histórico por número de préstamos descendente e id de libro "
            + "ascendente en empates. Agrupa todos los ejemplares e incluye activos, vencidos y devueltos; "
            + "excluye cancelados. Renovar no suma otro préstamo. Agrupación y límite se aplican en SQL. "
            + "Los títulos se obtienen por API de Catálogo en un lote, después de la lectura local. "
            + "Si falta un título o Catálogo falla, se conserva el ranking con titulo=null y datosIncompletos=true.")
    @ApiResponse(responseCode = "200", description = "Hasta diez libros; lista vacía si no hay préstamos no cancelados")
    public LibrosMasPrestadosResponse librosMasPrestados() { return estadisticas.librosMasPrestados(); }
}
