package com.biblioteca.comun.seguridad;

/**
 * Datos del usuario autenticado disponibles con {@code @AuthenticationPrincipal}.
 * El rol está normalizado: STUDENT, LIBRARIAN o ADMIN.
 */
public interface UsuarioAutenticado {
    long getId();
    String getEmail();
    String getNombre();
    String getRol();
}
