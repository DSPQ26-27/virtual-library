package com.biblioteca.prestamos.prestamo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Mismo formato de paginación que el catálogo y el panel React de #139. */
public record PaginaSupervisionResponse(
    List<PrestamoSupervisadoResponse> content,
    int page,
    int size,
    long totalElements,
    int totalPages,
    @Schema(description = "Faltan datos personales o títulos; se conservan los préstamos y sus totales")
    boolean datosIncompletos
) {}
