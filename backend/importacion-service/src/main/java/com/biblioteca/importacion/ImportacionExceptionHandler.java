package com.biblioteca.importacion;

import com.biblioteca.comun.seguridad.RespuestasErrorSeguridad;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Errores de /api/importaciones en ProblemDetail con código (§6.3). */
@RestControllerAdvice
public class ImportacionExceptionHandler {

    /** Importación inexistente: 404. */
    @ExceptionHandler(ImportacionNoEncontradaException.class)
    public ProblemDetail noEncontrada(ImportacionNoEncontradaException ex, HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.NOT_FOUND, "IMPORTACION_NO_ENCONTRADA", ex.getMessage(),
            request.getRequestURI());
    }

    /** Ya hay una importación en curso: 409. */
    @ExceptionHandler(ImportacionEnCursoException.class)
    public ProblemDetail enCurso(ImportacionEnCursoException ex, HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.CONFLICT, "IMPORTACION_EN_CURSO", ex.getMessage(),
            request.getRequestURI());
    }

    /** Id no numérico: 400. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail datosNoValidos(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.BAD_REQUEST, "DATOS_NO_VALIDOS", "Datos no válidos.",
            request.getRequestURI());
    }
}
