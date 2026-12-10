package com.biblioteca.prestamos.usuarios;

import com.biblioteca.comun.seguridad.RespuestasErrorSeguridad;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Errores de las llamadas a otros servicios, para todos los controladores (ProblemDetail, RFC 9457):
 * 503 SERVICIO_NO_DISPONIBLE con el nombre del servicio, y 403 USUARIO_NO_VALIDO.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class ErroresServiciosHandler {

    /** Un servicio del que depende la operación no responde: 503 {@code SERVICIO_NO_DISPONIBLE}. */
    @ExceptionHandler(ServicioNoDisponibleException.class)
    public ProblemDetail servicioNoDisponible(ServicioNoDisponibleException ex, HttpServletRequest request) {
        ProblemDetail problema = RespuestasErrorSeguridad.problema(HttpStatus.SERVICE_UNAVAILABLE,
            "SERVICIO_NO_DISPONIBLE", ex.getMessage(), request.getRequestURI());
        problema.setProperty("servicio", ex.getServicio());
        return problema;
    }

    /** El usuario del token no existe en Usuarios: 403 {@code USUARIO_NO_VALIDO}. */
    @ExceptionHandler(UsuarioNoValidoException.class)
    public ProblemDetail usuarioNoValido(UsuarioNoValidoException ex, HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.FORBIDDEN, "USUARIO_NO_VALIDO", ex.getMessage(),
            request.getRequestURI());
    }
}
