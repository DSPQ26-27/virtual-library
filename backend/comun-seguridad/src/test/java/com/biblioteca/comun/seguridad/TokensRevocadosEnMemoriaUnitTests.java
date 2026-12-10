package com.biblioteca.comun.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseCookie;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;

class TokensRevocadosEnMemoriaUnitTests {

    @Test
    void revocacionEnMemoriaCaducaConElToken() {
        AtomicReference<Instant> ahora = new AtomicReference<>(Instant.parse("2026-12-06T10:00:00Z"));
        Clock reloj = new Clock() {
            public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(java.time.ZoneId zone) { return this; }
            public Instant instant() { return ahora.get(); }
        };
        TokensRevocadosEnMemoria revocados = new TokensRevocadosEnMemoria(reloj);
        revocados.revocar("a", ahora.get().plusSeconds(60));
        revocados.revocar("ya-caducado", ahora.get().minusSeconds(1));
        assertThat(revocados.estaRevocado("a")).isTrue();
        assertThat(revocados.estaRevocado("ya-caducado")).isFalse();
        assertThat(revocados.estaRevocado("desconocido")).isFalse();
        ahora.set(ahora.get().plusSeconds(61));
        assertThat(revocados.estaRevocado("a")).isFalse();
        revocados.revocar("b", ahora.get().plusSeconds(60));
        assertThat(revocados.estaRevocado("b")).isTrue();
        assertThat(new TokensRevocadosEnMemoria().estaRevocado("a")).isFalse();
    }

}
