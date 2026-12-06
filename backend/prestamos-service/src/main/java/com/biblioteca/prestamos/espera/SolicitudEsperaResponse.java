package com.biblioteca.prestamos.espera;

import java.time.LocalDateTime;

public record SolicitudEsperaResponse(
        Long id,
        Long libroId,
        String titulo,
        LocalDateTime fechaSolicitud,
        EstadoSolicitudEspera estado
) {

    /** {@code titulo} viene de Catálogo; es null si Catálogo no ha respondido. */
    public static SolicitudEsperaResponse from(SolicitudEspera solicitud, String titulo) {
        return new SolicitudEsperaResponse(
                solicitud.getId(),
                solicitud.getLibroId(),
                titulo,
                solicitud.getFechaSolicitud(),
                solicitud.getEstado()
        );
    }
}
