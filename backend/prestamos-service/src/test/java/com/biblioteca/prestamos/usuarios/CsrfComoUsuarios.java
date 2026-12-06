package com.biblioteca.prestamos.usuarios;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;

/**
 * Genera un par cookie XSRF-TOKEN + cabecera X-CSRF-TOKEN igual que GET /api/auth/csrf del servicio
 * de Usuarios: la cookie guarda el token y la respuesta JSON da su versión enmascarada (XOR), que es
 * la que el frontend envía en la cabecera. Sirve para comprobar que prestamos-service acepta, sin estado,
 * el token CSRF creado por otro servicio.
 */
public final class CsrfComoUsuarios {

    public record Csrf(Cookie cookie, String cabecera) {}

    private CsrfComoUsuarios() {}

    public static Csrf generar() {
        String valor = UUID.randomUUID().toString();
        var request = new MockHttpServletRequest();
        new XorCsrfTokenRequestAttributeHandler().handle(request, new MockHttpServletResponse(),
            () -> new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", valor));
        CsrfToken enmascarado = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return new Csrf(new Cookie("XSRF-TOKEN", valor), enmascarado.getToken());
    }
}
