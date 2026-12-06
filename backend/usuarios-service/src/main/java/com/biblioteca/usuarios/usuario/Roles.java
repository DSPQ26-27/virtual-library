package com.biblioteca.usuarios.usuario;

import java.util.Locale;
import java.util.Optional;

/**
 * Normaliza el rol guardado en la tabla (en español o en inglés) al nombre que usan
 * la seguridad y los demás servicios: STUDENT, LIBRARIAN o ADMIN.
 */
public final class Roles {

    private Roles() {}

    /** Rol normalizado, o vacío si el valor no es un rol admitido. */
    public static Optional<String> canonico(String valor) {
        if (valor == null) {
            return Optional.empty();
        }
        return switch (valor.trim().toUpperCase(Locale.ROOT)) {
            case "ESTUDIANTE", "STUDENT" -> Optional.of("STUDENT");
            case "BIBLIOTECARIO", "LIBRARIAN" -> Optional.of("LIBRARIAN");
            case "ADMINISTRADOR", "ADMIN" -> Optional.of("ADMIN");
            default -> Optional.empty();
        };
    }
}
