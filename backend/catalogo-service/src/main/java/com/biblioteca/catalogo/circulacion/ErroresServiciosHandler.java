package com.biblioteca.catalogo.circulacion;

import com.biblioteca.comun.seguridad.RespuestasErrorSeguridad;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 503 SERVICIO_NO_DISPONIBLE (ProblemDetail) cuando circulación no responde, para todos los controladores. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ErroresServiciosHandler {

    /** Préstamos no responde: 503 {@code SERVICIO_NO_DISPONIBLE}. */
    @ExceptionHandler(ServicioNoDisponibleException.class)
    public ProblemDetail servicioNoDisponible(ServicioNoDisponibleException ex, HttpServletRequest request) {
        ProblemDetail problema = RespuestasErrorSeguridad.problema(HttpStatus.SERVICE_UNAVAILABLE,
            "SERVICIO_NO_DISPONIBLE", ex.getMessage(), request.getRequestURI());
        problema.setProperty("servicio", ex.getServicio());
        return problema;
    }
}
