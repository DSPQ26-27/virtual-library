package com.biblioteca.prestamos.prestamo;

/** El préstamo no existe o es de otro estudiante (HTTP 404). */
public class PrestamoNoEncontradoException extends RuntimeException {
    public PrestamoNoEncontradoException() {
        super("Préstamo no encontrado.");
    }
}
