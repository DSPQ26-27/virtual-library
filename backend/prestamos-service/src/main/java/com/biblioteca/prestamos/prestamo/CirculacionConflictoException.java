package com.biblioteca.prestamos.prestamo;

/** Cambio de circulación incompatible con el estado actual (409 con código). */
public class CirculacionConflictoException extends RuntimeException {
    private final String codigo;

    public CirculacionConflictoException(String codigo, String mensaje) {
        super(mensaje);
        this.codigo = codigo;
    }

    public String getCodigo() { return codigo; }
}
