package com.biblioteca.comun.seguridad;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * Aplica la seguridad común a la cadena de filtros de un servicio: sin sesión HTTP, autenticación
 * por cookie JWT, token interno en {@code /internal/**} y errores 401/403 en ProblemDetail.
 * Las reglas de autorización siguen siendo responsabilidad de cada servicio.
 */
public class SeguridadComun {

    private final JwtCookieAuthenticationFilter filtroJwt;
    private final InternalTokenFilter filtroInterno;
    private final RespuestasErrorSeguridad errores;

    public SeguridadComun(JwtCookieAuthenticationFilter filtroJwt, InternalTokenFilter filtroInterno,
                          RespuestasErrorSeguridad errores) {
        this.filtroJwt = filtroJwt;
        this.filtroInterno = filtroInterno;
        this.errores = errores;
    }

    /**
     * Añade a la cadena de filtros del servicio la parte común: sin sesión, JWT en cookie, token interno y errores 401/403.
     */
    public HttpSecurity aplicar(HttpSecurity http) throws Exception {
        return http
            .sessionManagement(sesion -> sesion.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // Sin sesión, SessionManagementFilter trata cada petición con JWT como un login nuevo y
            // la estrategia CSRF por defecto borraba la cookie XSRF-TOKEN en cada respuesta
            // autenticada: la siguiente escritura con el token pedido antes fallaba con 403. El
            // servicio de Usuarios rota el token CSRF explícitamente al hacer login (AuthController).
            .csrf(csrf -> csrf.sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
            .addFilterBefore(filtroJwt, AnonymousAuthenticationFilter.class)
            .addFilterBefore(filtroInterno, AuthorizationFilter.class)
            .exceptionHandling(e -> e.authenticationEntryPoint(errores).accessDeniedHandler(errores));
    }
}
