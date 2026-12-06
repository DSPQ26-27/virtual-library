package com.biblioteca.prestamos.prestamo;

import java.util.List;

/** {@code datosIncompletos}: Catálogo no ha respondido y los préstamos salen sin título. */
public record MisPrestamosResponse(List<PrestamoListadoResponse> activos,
    List<PrestamoListadoResponse> historial, boolean datosIncompletos) {}
