package com.biblioteca.comun.seguridad;

import java.time.Instant;

/** Resultado de validar un JWT: usuario, identificador (jti) y caducidad. */
public record TokenValidado(UsuarioToken usuario, String jti, Instant expiracion) {}
