package com.biblioteca.prestamos.usuarios;

/** El usuario del token no existe en el servicio de Usuarios (403). */
public class UsuarioNoValidoException extends RuntimeException {
    public UsuarioNoValidoException() {
        super("Tu usuario no es válido. Vuelve a iniciar sesión.");
    }
}
