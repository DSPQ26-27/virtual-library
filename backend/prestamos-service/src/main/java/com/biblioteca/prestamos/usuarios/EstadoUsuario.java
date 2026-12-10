package com.biblioteca.prestamos.usuarios;

/** Estado de un usuario según el servicio de Usuarios: activo y rol normalizado (STUDENT, LIBRARIAN, ADMIN). */
public record EstadoUsuario(long id, boolean activo, String rol) {

    public static final String ROL_ESTUDIANTE = "STUDENT";

    /** Cuenta activa y con rol STUDENT. */
    public boolean esEstudianteActivo() {
        return activo && ROL_ESTUDIANTE.equals(rol);
    }
}
