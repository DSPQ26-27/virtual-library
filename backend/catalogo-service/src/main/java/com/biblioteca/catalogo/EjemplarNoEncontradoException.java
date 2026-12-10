package com.biblioteca.catalogo;

/** La copia no existe o no es de ese libro (HTTP 404). */
public class EjemplarNoEncontradoException extends RuntimeException {
    public EjemplarNoEncontradoException() {
        super("El ejemplar no existe para este libro.");
    }
}
