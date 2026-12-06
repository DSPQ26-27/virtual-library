package com.biblioteca.usuarios.interno;

public class UsuarioNoEncontradoException extends RuntimeException {
    public UsuarioNoEncontradoException() {
        super("El usuario no existe.");
    }
}
