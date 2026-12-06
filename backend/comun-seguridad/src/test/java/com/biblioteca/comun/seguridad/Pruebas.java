package com.biblioteca.comun.seguridad;

import java.time.Duration;

/** Utilidades compartidas por las pruebas del módulo. */
final class Pruebas {
    static final String SECRETO = "secreto-de-pruebas-con-mas-de-32-bytes-0123456789";

    private Pruebas() {}

    static SeguridadProperties propiedades() {
        return propiedades(SECRETO);
    }

    static SeguridadProperties propiedades(String secreto) {
        SeguridadProperties p = new SeguridadProperties();
        p.getJwt().setSecret(secreto);
        p.getJwt().setExpiracion(Duration.ofMinutes(30));
        p.getInterno().setToken("token-interno-de-pruebas");
        return p;
    }

    static UsuarioToken ana() {
        return new UsuarioToken(7, "ana@example.com", "Ana", "STUDENT");
    }
}
