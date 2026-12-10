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

class UsuarioTokenUnitTests {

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
