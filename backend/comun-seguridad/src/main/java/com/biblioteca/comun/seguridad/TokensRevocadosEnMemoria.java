package com.biblioteca.comun.seguridad;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Revocación en memoria de la instancia: suficiente con una sola instancia por servicio. Con varias instancias
 * hará falta un almacén compartido (otra implementación de {@link TokensRevocados}).
 */
public class TokensRevocadosEnMemoria implements TokensRevocados {

    private final Map<String, Instant> revocados = new ConcurrentHashMap<>();
    private final Clock clock;

    public TokensRevocadosEnMemoria() {
        this(Clock.systemUTC());
    }

    public TokensRevocadosEnMemoria(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void revocar(String jti, Instant expiracion) {
        Instant ahora = clock.instant();
        revocados.values().removeIf(caducidad -> !caducidad.isAfter(ahora));
        if (expiracion.isAfter(ahora)) {
            revocados.put(jti, expiracion);
        }
    }

    @Override
    public boolean estaRevocado(String jti) {
        Instant caducidad = revocados.get(jti);
        return caducidad != null && caducidad.isAfter(clock.instant());
    }
}
