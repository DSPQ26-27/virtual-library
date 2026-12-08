package com.biblioteca.prestamos.prestamo;

/** El estudiante ya tiene el máximo de préstamos activos. */
public class LimitePrestamosException extends PrestamoRechazadoException {
    /** @param maximo máximo de préstamos activos de la configuración vigente (US18) */
    public LimitePrestamosException(int maximo) {
        super("LIMITE_PRESTAMOS", "Has alcanzado el límite de " + maximo
            + (maximo == 1 ? " préstamo activo." : " préstamos activos."));
    }
}
