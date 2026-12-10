package com.biblioteca.prestamos.prestamo;

import com.biblioteca.comun.seguridad.RespuestasErrorSeguridad;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Filtros inválidos de US13 en el formato de errores común. */
@RestControllerAdvice(assignableTypes = SupervisionPrestamosController.class)
public class SupervisionExceptionHandler {
    /** Filtro, página u orden no válidos: 400 {@code FILTROS_NO_VALIDOS}. */
    @ExceptionHandler({SupervisionPrestamosService.ConsultaInvalidaException.class, MethodArgumentTypeMismatchException.class})
    public ProblemDetail consultaInvalida(HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.BAD_REQUEST, "FILTROS_NO_VALIDOS",
            "Los filtros de supervisión no son válidos.", request.getRequestURI());
    }
}
