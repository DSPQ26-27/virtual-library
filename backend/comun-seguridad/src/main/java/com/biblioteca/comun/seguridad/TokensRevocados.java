package com.biblioteca.comun.seguridad;

import java.time.Instant;

/** Lista de tokens anulados antes de caducar (logout). */
public interface TokensRevocados {
    void revocar(String jti, Instant expiracion);
    boolean estaRevocado(String jti);
}
