package com.biblioteca.importacion;

/** La importación pedida no existe (HTTP 404). */
public class ImportacionNoEncontradaException extends RuntimeException {
    public ImportacionNoEncontradaException() {
        super("La importación no existe.");
    }
}
