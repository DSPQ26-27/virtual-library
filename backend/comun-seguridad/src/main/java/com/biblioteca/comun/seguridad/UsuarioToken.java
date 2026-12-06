package com.biblioteca.comun.seguridad;

import java.util.Objects;

/** Principal construido a partir de los claims de un JWT válido. */
public record UsuarioToken(long id, String email, String nombre, String rol) implements UsuarioAutenticado {

    public UsuarioToken {
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(nombre, "nombre");
        Objects.requireNonNull(rol, "rol");
    }

    @Override public long getId() { return id; }
    @Override public String getEmail() { return email; }
    @Override public String getNombre() { return nombre; }
    @Override public String getRol() { return rol; }
}
