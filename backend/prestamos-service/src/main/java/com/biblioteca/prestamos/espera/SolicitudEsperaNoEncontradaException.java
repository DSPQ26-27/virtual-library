package com.biblioteca.prestamos.espera;

/** La solicitud no existe o es de otro estudiante (HTTP 404). */
public class SolicitudEsperaNoEncontradaException extends RuntimeException {
    public SolicitudEsperaNoEncontradaException() {
        super("La solicitud no existe o no te pertenece.");
    }
}
