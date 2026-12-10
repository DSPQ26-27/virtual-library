package com.biblioteca.importacion;

/** Ya hay una importación en marcha (HTTP 409). */
public class ImportacionEnCursoException extends RuntimeException {
    public ImportacionEnCursoException() {
        super("Ya hay una importación en curso. Espera a que termine.");
    }
}
