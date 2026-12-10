package com.biblioteca.prestamos.espera;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Cuerpo de {@code POST /api/espera}: el libro que se quiere esperar. */
public record SolicitudEsperaRequest(
        @NotNull(message = "Indica el libro para la lista de espera.")
        @Positive(message = "El identificador del libro debe ser positivo.")
        Long libroId
) {}
