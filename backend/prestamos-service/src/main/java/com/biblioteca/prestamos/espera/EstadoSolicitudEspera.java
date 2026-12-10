package com.biblioteca.prestamos.espera;

/**
 * Estados de una solicitud de espera: PENDIENTE (en la cola), ASIGNADA (ya tiene préstamo)
 * o CANCELADA (la retiró el estudiante).
 */
public enum EstadoSolicitudEspera {
    PENDIENTE,
    ASIGNADA,
    CANCELADA
}
