package com.biblioteca.prestamos.catalogo;

/** El libro no existe en Catálogo o está retirado (HTTP 404). */
public class LibroNoEncontradoException extends RuntimeException {
    public LibroNoEncontradoException() {
        super("El libro no existe.");
    }
}
