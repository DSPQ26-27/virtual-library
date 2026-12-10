package com.biblioteca.prestamos.prestamo;

import java.time.LocalDateTime;

/** Respuesta de una devolución: préstamo, nuevo estado y fecha de devolución. */
public record DevolucionResponse(Long id, EstadoPrestamo estado, LocalDateTime fechaDevolucion) {}
