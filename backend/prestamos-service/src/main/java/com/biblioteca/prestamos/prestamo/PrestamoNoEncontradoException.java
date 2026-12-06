package com.biblioteca.prestamos.prestamo;

public class PrestamoNoEncontradoException extends RuntimeException {
    public PrestamoNoEncontradoException() {
        super("Préstamo no encontrado.");
    }
}
