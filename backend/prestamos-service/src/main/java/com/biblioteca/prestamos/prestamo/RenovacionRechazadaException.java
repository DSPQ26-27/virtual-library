package com.biblioteca.prestamos.prestamo;

/** Renovación que incumple una regla (HTTP 409), con su código: por ejemplo {@code LIMITE_RENOVACIONES}. */
public class RenovacionRechazadaException extends PrestamoRechazadoException {
    public RenovacionRechazadaException(String codigo, String mensaje) {
        super(codigo, mensaje);
    }
}
