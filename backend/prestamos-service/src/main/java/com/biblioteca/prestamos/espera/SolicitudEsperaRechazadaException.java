package com.biblioteca.prestamos.espera;

/**
 * Solicitud que incumple una regla de la lista de espera (HTTP 409), con su código: por ejemplo
 * {@code SOLICITUD_DUPLICADA} o {@code EJEMPLARES_DISPONIBLES}.
 */
public class SolicitudEsperaRechazadaException extends RuntimeException {

    private final String codigo;

    public SolicitudEsperaRechazadaException(String codigo, String mensaje) {
        super(mensaje);
        this.codigo = codigo;
    }

    public String getCodigo() {
        return codigo;
    }
}
