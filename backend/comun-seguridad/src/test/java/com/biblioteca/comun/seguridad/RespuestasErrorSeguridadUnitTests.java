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

class RespuestasErrorSeguridadUnitTests {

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

}
