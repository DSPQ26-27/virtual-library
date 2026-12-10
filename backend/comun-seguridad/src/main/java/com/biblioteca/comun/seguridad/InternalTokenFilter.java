package com.biblioteca.comun.seguridad;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Protege {@code /internal/**}: exige la cabecera {@code X-Internal-Token} igual a {@code seguridad.interno.token}
 * (comparación en tiempo constante). Si coincide, autentica la llamada con el rol {@code INTERNAL};
 * si no, responde 401 con ProblemDetail. Con el token sin configurar se rechazan todas las llamadas.
 */
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String CABECERA = "X-Internal-Token";
    public static final String PREFIJO = "/internal/";
    public static final String ROL = "INTERNAL";

    private final byte[] esperado;
    private final RespuestasErrorSeguridad errores;

    public InternalTokenFilter(String token, RespuestasErrorSeguridad errores) {
        this.esperado = token == null ? new byte[0] : token.getBytes(StandardCharsets.UTF_8);
        this.errores = errores;
    }

    /** Solo actúa en las rutas {@code /internal/**}. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String ruta = request.getRequestURI().substring(request.getContextPath().length());
        return !(ruta.equals("/internal") || ruta.startsWith(PREFIJO));
    }

    /**
     * Compara la cabecera X-Internal-Token con el token configurado: si coincide, rol INTERNAL; si no, 401.
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String recibido = request.getHeader(CABECERA);
        if (esperado.length == 0 || recibido == null
            || !MessageDigest.isEqual(esperado, recibido.getBytes(StandardCharsets.UTF_8))) {
            errores.noAutenticado(request, response, "Token interno ausente o incorrecto.");
            return;
        }
        SecurityContext contexto = SecurityContextHolder.createEmptyContext();
        contexto.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("servicio-interno", null,
            List.of(new SimpleGrantedAuthority("ROLE_" + ROL))));
        SecurityContextHolder.setContext(contexto);
        chain.doFilter(request, response);
    }
}
