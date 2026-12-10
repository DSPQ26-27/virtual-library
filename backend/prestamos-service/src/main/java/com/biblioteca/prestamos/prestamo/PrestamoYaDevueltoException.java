package com.biblioteca.prestamos.prestamo;

/** El préstamo ya estaba devuelto (HTTP 409). */
public class PrestamoYaDevueltoException extends RuntimeException {
    public PrestamoYaDevueltoException() {
        super("El préstamo ya ha sido devuelto.");
    }
}
