package com.biblioteca.comun.seguridad;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * Respuestas 401/403 uniformes en formato RFC 9457 ({@code application/problem+json}) con el campo
 * {@code codigo}. Se mantiene también {@code message}, que es el campo que ya lee el frontend.
 */
public class RespuestasErrorSeguridad implements AuthenticationEntryPoint, AccessDeniedHandler {

    public static final String NO_AUTENTICADO = "NO_AUTENTICADO";
    public static final String ACCESO_DENEGADO = "ACCESO_DENEGADO";
    public static final String MENSAJE_NO_AUTENTICADO = "Autenticación requerida.";
    public static final String MENSAJE_ACCESO_DENEGADO = "Acceso denegado.";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Petición sin autenticación válida: 401 {@code NO_AUTENTICADO}. */
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException exception) throws IOException {
        noAutenticado(request, response, MENSAJE_NO_AUTENTICADO);
    }

    /** Usuario autenticado sin permiso (rol o CSRF): 403 {@code ACCESO_DENEGADO}. */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException exception) throws IOException {
        escribir(request, response, HttpStatus.FORBIDDEN, ACCESO_DENEGADO, MENSAJE_ACCESO_DENEGADO);
    }

    /** Escribe un 401 con el detalle indicado. */
    public void noAutenticado(HttpServletRequest request, HttpServletResponse response, String detalle)
            throws IOException {
        escribir(request, response, HttpStatus.UNAUTHORIZED, NO_AUTENTICADO, detalle);
    }

    /** Construye el ProblemDetail (también útil para {@code @ExceptionHandler} de los servicios). */
    public static ProblemDetail problema(HttpStatus estado, String codigo, String detalle, String ruta) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(estado, detalle);
        problema.setInstance(URI.create(ruta));
        problema.setProperty("codigo", codigo);
        problema.setProperty("message", detalle);
        return problema;
    }

    private void escribir(HttpServletRequest request, HttpServletResponse response, HttpStatus estado,
                          String codigo, String detalle) throws IOException {
        ProblemDetail problema = problema(estado, codigo, detalle, request.getRequestURI());
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("type", problema.getType() == null ? "about:blank" : problema.getType().toString());
        cuerpo.put("title", problema.getTitle());
        cuerpo.put("status", problema.getStatus());
        cuerpo.put("detail", problema.getDetail());
        cuerpo.put("instance", problema.getInstance().toString());
        if (problema.getProperties() != null) {
            cuerpo.putAll(problema.getProperties());
        }
        response.setStatus(estado.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/problem+json;charset=UTF-8");
        response.getWriter().write(JSON.writeValueAsString(cuerpo));
    }
}
