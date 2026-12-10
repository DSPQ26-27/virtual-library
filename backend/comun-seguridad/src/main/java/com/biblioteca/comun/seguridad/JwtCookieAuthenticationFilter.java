package com.biblioteca.comun.seguridad;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Autentica la petición con el JWT de la cookie. Si falta, es inválido, ha caducado o está
 * revocado, la petición sigue como anónima y las reglas de autorización responden 401.
 */
public class JwtCookieAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final CookieJwt cookieJwt;
    private final TokensRevocados revocados;

    public JwtCookieAuthenticationFilter(JwtService jwtService, CookieJwt cookieJwt, TokensRevocados revocados) {
        this.jwtService = jwtService;
        this.cookieJwt = cookieJwt;
        this.revocados = revocados;
    }

    /** Lee la cookie, valida el JWT y, si es correcto y no está revocado, deja al usuario autenticado. */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        cookieJwt.leer(request)
            .flatMap(jwtService::validar)
            .filter(token -> !revocados.estaRevocado(token.jti()))
            .ifPresent(token -> {
                UsuarioToken usuario = token.usuario();
                var autenticacion = UsernamePasswordAuthenticationToken.authenticated(usuario, null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + usuario.rol())));
                autenticacion.setDetails(token);
                SecurityContext contexto = SecurityContextHolder.createEmptyContext();
                contexto.setAuthentication(autenticacion);
                SecurityContextHolder.setContext(contexto);
            });
        chain.doFilter(request, response);
    }
}
