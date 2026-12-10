package com.biblioteca.comun.seguridad;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Optional;
import org.springframework.http.ResponseCookie;

/** Crea, expira y lee la cookie HttpOnly que transporta el JWT. */
public class CookieJwt {

    private final String nombre;
    private final boolean secure;
    private final Duration maxAge;

    public CookieJwt(SeguridadProperties properties) {
        this.nombre = properties.getJwt().getCookie();
        this.secure = properties.getJwt().isCookieSecure();
        this.maxAge = properties.getJwt().getExpiracion();
    }

    /** Nombre de la cookie del JWT ({@code BIBLIOTECA_TOKEN} por defecto). */
    public String nombre() {
        return nombre;
    }

    /** Cookie con el token: HttpOnly, SameSite=Lax, Path=/, Max-Age = validez del token. */
    public ResponseCookie crear(String token) {
        return base(token).maxAge(maxAge).build();
    }

    /** Cookie vacía con Max-Age=0 para borrar la del navegador. */
    public ResponseCookie expirada() {
        return base("").maxAge(Duration.ZERO).build();
    }

    /** Lee el JWT de la cookie de la petición, si viene. */
    public Optional<String> leer(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie cookie : cookies) {
            if (nombre.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return Optional.of(cookie.getValue());
            }
        }
        return Optional.empty();
    }

    private ResponseCookie.ResponseCookieBuilder base(String valor) {
        return ResponseCookie.from(nombre, valor).httpOnly(true).secure(secure).sameSite("Lax").path("/");
    }
}
