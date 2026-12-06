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

class ComponentesSeguridadTests {

    @Test
    void cookieJwtEsHttpOnlyLaxYConCaducidad() {
        SeguridadProperties p = Pruebas.propiedades();
        p.getJwt().setCookieSecure(true);
        CookieJwt cookies = new CookieJwt(p);
        ResponseCookie cookie = cookies.crear("abc");
        assertThat(cookies.nombre()).isEqualTo("BIBLIOTECA_TOKEN");
        assertThat(cookie.toString()).contains("BIBLIOTECA_TOKEN=abc", "Path=/", "Max-Age=1800", "Secure",
            "HttpOnly", "SameSite=Lax");
        ResponseCookie expirada = cookies.expirada();
        assertThat(expirada.getMaxAge()).isEqualTo(Duration.ZERO);
        assertThat(expirada.getValue()).isEmpty();
        assertThat(expirada.isHttpOnly()).isTrue();
    }

    @Test
    void cookieJwtLeeSoloSuCookie() {
        CookieJwt cookies = new CookieJwt(Pruebas.propiedades());
        MockHttpServletRequest sin = new MockHttpServletRequest();
        assertThat(cookies.leer(sin)).isEmpty();
        MockHttpServletRequest otras = new MockHttpServletRequest();
        otras.setCookies(new Cookie("XSRF-TOKEN", "x"), new Cookie("BIBLIOTECA_TOKEN", ""));
        assertThat(cookies.leer(otras)).isEmpty();
        MockHttpServletRequest con = new MockHttpServletRequest();
        con.setCookies(new Cookie("BIBLIOTECA_TOKEN", "valor"));
        assertThat(cookies.leer(con)).contains("valor");
    }

    @Test
    void respuestasDeErrorSonProblemDetailConCodigo() throws Exception {
        RespuestasErrorSeguridad errores = new RespuestasErrorSeguridad();
        MockHttpServletResponse r401 = new MockHttpServletResponse();
        errores.commence(new MockHttpServletRequest("GET", "/api/libros"), r401,
            new InsufficientAuthenticationException("x"));
        assertThat(r401.getStatus()).isEqualTo(401);
        assertThat(r401.getContentType()).isEqualTo("application/problem+json;charset=UTF-8");
        assertThat(r401.getContentAsString()).contains("\"status\":401", "\"codigo\":\"NO_AUTENTICADO\"",
            "\"message\":\"Autenticación requerida.\"", "\"detail\":\"Autenticación requerida.\"",
            "\"instance\":\"/api/libros\"", "\"title\":\"Unauthorized\"");

        MockHttpServletResponse r403 = new MockHttpServletResponse();
        errores.handle(new MockHttpServletRequest("POST", "/api/libros"), r403, new AccessDeniedException("x"));
        assertThat(r403.getStatus()).isEqualTo(403);
        assertThat(r403.getContentAsString()).contains("\"codigo\":\"ACCESO_DENEGADO\"",
            "\"message\":\"Acceso denegado.\"");

        ProblemDetail problema = RespuestasErrorSeguridad.problema(HttpStatus.FORBIDDEN,
            RespuestasErrorSeguridad.ACCESO_DENEGADO, "No", "/x");
        assertThat(problema.getProperties()).containsEntry("codigo", "ACCESO_DENEGADO");
    }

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

    @Test
    void usuarioTokenExigeDatos() {
        UsuarioToken u = Pruebas.ana();
        assertThat(u.getId()).isEqualTo(7);
        assertThat(u.getEmail()).isEqualTo("ana@example.com");
        assertThat(u.getNombre()).isEqualTo("Ana");
        assertThat(u.getRol()).isEqualTo("STUDENT");
        org.assertj.core.api.Assertions.assertThatNullPointerException()
            .isThrownBy(() -> new UsuarioToken(1, null, "n", "r"));
    }
}
