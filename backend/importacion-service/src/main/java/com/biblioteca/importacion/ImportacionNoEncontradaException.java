package com.biblioteca.importacion;

public class ImportacionNoEncontradaException extends RuntimeException {
    public ImportacionNoEncontradaException() {
        super("La importación no existe.");
    }
}
