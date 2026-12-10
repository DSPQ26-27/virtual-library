package com.biblioteca.prestamos.aviso;

import com.biblioteca.comun.seguridad.RespuestasErrorSeguridad;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/** Errores de {@code /api/avisos} en ProblemDetail con código. */
@RestControllerAdvice(assignableTypes = AvisoController.class)
public class AvisoExceptionHandler {
    /** Aviso inexistente o ajeno: 404 {@code AVISO_NO_ENCONTRADO}. */
    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail noEncontrado(ResponseStatusException error, HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.NOT_FOUND, "AVISO_NO_ENCONTRADO",
            error.getReason(), request.getRequestURI());
    }

    /** Id no numérico en la URL: 400 {@code DATOS_NO_VALIDOS}. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail idInvalido(HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.BAD_REQUEST, "DATOS_NO_VALIDOS",
            "El identificador del aviso debe ser numérico.", request.getRequestURI());
    }
}
