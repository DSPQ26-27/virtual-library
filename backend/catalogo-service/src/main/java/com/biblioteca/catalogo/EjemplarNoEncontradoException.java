package com.biblioteca.catalogo;

public class EjemplarNoEncontradoException extends RuntimeException {
    public EjemplarNoEncontradoException() {
        super("El ejemplar no existe para este libro.");
    }
}
