package com.biblioteca.comun.seguridad;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Propiedades {@code seguridad.*} compartidas por el monolito y los microservicios. */
@ConfigurationProperties("seguridad")
public class SeguridadProperties {

    private final Jwt jwt = new Jwt();
    private final Interno interno = new Interno();

    public Jwt getJwt() {
        return jwt;
    }

    public Interno getInterno() {
        return interno;
    }

    public static class Jwt {
        /** Secreto HS256 (variable JWT_SECRET); mínimo 32 bytes. */
        private String secret;
        /** Nombre de la cookie que transporta el JWT. */
        private String cookie = "BIBLIOTECA_TOKEN";
        /** Validez del token y Max-Age de la cookie. */
        private Duration expiracion = Duration.ofMinutes(30);
        /** Atributo Secure de las cookies (activar con HTTPS). */
        private boolean cookieSecure;
        /** Emisor (claim iss) que se firma y se exige al validar. */
        private String emisor = "biblioteca-virtual";

        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }
        public String getCookie() { return cookie; }
        public void setCookie(String cookie) { this.cookie = cookie; }
        public Duration getExpiracion() { return expiracion; }
        public void setExpiracion(Duration expiracion) { this.expiracion = expiracion; }
        public boolean isCookieSecure() { return cookieSecure; }
        public void setCookieSecure(boolean cookieSecure) { this.cookieSecure = cookieSecure; }
        public String getEmisor() { return emisor; }
        public void setEmisor(String emisor) { this.emisor = emisor; }
    }

    public static class Interno {
        /** Token compartido para {@code /internal/**} (variable INTERNAL_TOKEN). Vacío: se rechaza todo. */
        private String token = "";

        public String getToken() { return token; }
        public void setToken(String token) { this.token = token; }
    }
}
