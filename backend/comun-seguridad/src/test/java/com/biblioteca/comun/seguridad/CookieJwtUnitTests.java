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

class CookieJwtUnitTests {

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

}
