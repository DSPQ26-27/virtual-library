package com.biblioteca.usuarios.interno;

/** El usuario pedido por la API interna no existe (HTTP 404). */
public class UsuarioNoEncontradoException extends RuntimeException {
    public UsuarioNoEncontradoException() {
        super("El usuario no existe.");
    }
}
