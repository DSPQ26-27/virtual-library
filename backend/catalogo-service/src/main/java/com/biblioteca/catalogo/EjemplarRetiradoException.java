package com.biblioteca.catalogo;

/** La copia ya estaba retirada y no se puede modificar (HTTP 409). */
public class EjemplarRetiradoException extends RuntimeException {
    public EjemplarRetiradoException() {
        super("No se puede editar un ejemplar retirado.");
    }
}
