package com.biblioteca.catalogo;

/** La copia tiene un préstamo activo y no se puede retirar ni marcar disponible (HTTP 409). */
public class EjemplarConPrestamoActivoException extends RuntimeException {
    public EjemplarConPrestamoActivoException(String message) {
        super(message);
    }
}
