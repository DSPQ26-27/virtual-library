package com.biblioteca.usuarios.interno;

import com.biblioteca.usuarios.usuario.Usuario;

/** Datos mínimos para identificar al estudiante de un préstamo; nunca incluye credenciales. */
public record UsuarioResumen(long id, String nombre, String email) {
    static UsuarioResumen de(Usuario usuario) {
        return new UsuarioResumen(usuario.getId(), usuario.getNombre(), usuario.getEmail());
    }
}
