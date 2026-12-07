package com.biblioteca.prestamos.prestamo;

import java.time.LocalDateTime;

/** Estado de consulta de US13; VENCIDO se calcula y no se almacena en la entidad Prestamo. */
public enum EstadoSupervision {
    ACTIVO, VENCIDO, DEVUELTO;

    static EstadoSupervision de(EstadoPrestamo estado, LocalDateTime vencimiento, LocalDateTime ahora) {
        if (estado == EstadoPrestamo.DEVUELTO) return DEVUELTO;
        if (estado != EstadoPrestamo.ACTIVO) throw new IllegalArgumentException("El préstamo no está activo ni devuelto.");
        return vencimiento.isAfter(ahora) ? ACTIVO : VENCIDO;
    }
}
