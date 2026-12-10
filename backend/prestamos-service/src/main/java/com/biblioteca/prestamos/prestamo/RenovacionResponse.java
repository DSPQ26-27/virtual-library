package com.biblioteca.prestamos.prestamo;

import java.time.LocalDateTime;

/** Respuesta de una renovación: préstamo, estado, renovaciones hechas y nuevo vencimiento. */
public record RenovacionResponse(Long id, EstadoPrestamo estado,
    int numeroRenovaciones, LocalDateTime fechaVencimiento) {}
