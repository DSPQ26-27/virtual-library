package com.biblioteca.prestamos.estadistica;

import io.swagger.v3.oas.annotations.media.Schema;

/** Respuesta del resumen de estadísticas: préstamos activos y vencidos. */
public record ResumenEstadisticasResponse(
    @Schema(description = "Préstamos pendientes cuyo vencimiento aún no se ha alcanzado", minimum = "0")
    long activos,
    @Schema(description = "Préstamos pendientes con vencimiento alcanzado, incluido el instante exacto", minimum = "0")
    long vencidos
) {}
