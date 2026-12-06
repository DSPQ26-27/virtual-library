package com.biblioteca.usuarios.auth;

/** Se lanza cuando el correo ya pertenece a otra cuenta (HTTP 409). */
public class EmailAlreadyRegisteredException extends RuntimeException {
    public EmailAlreadyRegisteredException() {
        super("Ya existe una cuenta con ese correo electrónico.");
    }
}
