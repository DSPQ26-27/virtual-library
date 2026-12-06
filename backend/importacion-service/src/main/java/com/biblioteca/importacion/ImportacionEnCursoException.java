package com.biblioteca.importacion;

public class ImportacionEnCursoException extends RuntimeException {
    public ImportacionEnCursoException() {
        super("Ya hay una importación en curso. Espera a que termine.");
    }
}
