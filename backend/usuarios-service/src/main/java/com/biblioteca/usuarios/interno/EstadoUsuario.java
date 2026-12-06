package com.biblioteca.usuarios.interno;

import com.biblioteca.usuarios.usuario.Roles;
import com.biblioteca.usuarios.usuario.Usuario;

/**
 * Estado de un usuario para otros servicios: si está activo y su rol normalizado
 * (STUDENT, LIBRARIAN o ADMIN; null si el rol guardado no es válido).
 */
public record EstadoUsuario(long id, boolean activo, String rol) {

    static EstadoUsuario de(Usuario usuario) {
        return new EstadoUsuario(usuario.getId(), usuario.isActivo(), Roles.canonico(usuario.getRol()).orElse(null));
    }
}
