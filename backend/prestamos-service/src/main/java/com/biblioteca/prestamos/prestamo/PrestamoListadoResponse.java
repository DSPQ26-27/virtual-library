package com.biblioteca.prestamos.prestamo;

import java.time.LocalDateTime;

/** Un préstamo de «Mis préstamos»; {@code titulo} viene de Catálogo y es null si no ha respondido. */
public record PrestamoListadoResponse(Long id, Long libroId, String titulo,
    LocalDateTime fechaPrestamo, LocalDateTime fechaVencimiento,
    LocalDateTime fechaDevolucion, EstadoPrestamo estado, int numeroRenovaciones) {

    /** Fila leída de la base de datos, todavía sin título. */
    public record Fila(Long id, Long libroId, LocalDateTime fechaPrestamo, LocalDateTime fechaVencimiento,
                       LocalDateTime fechaDevolucion, EstadoPrestamo estado, int numeroRenovaciones) {
        PrestamoListadoResponse conTitulo(String titulo) {
            return new PrestamoListadoResponse(id, libroId, titulo, fechaPrestamo, fechaVencimiento,
                fechaDevolucion, estado, numeroRenovaciones);
        }
    }
}
