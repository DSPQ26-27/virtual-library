package com.biblioteca.catalogo;

/** Ya existe otra copia con ese código (HTTP 409). */
public class CodigoEjemplarDuplicadoException extends RuntimeException {
    public CodigoEjemplarDuplicadoException() {
        super("Ya existe un ejemplar con ese código.");
    }
}
