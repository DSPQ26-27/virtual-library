package com.biblioteca.catalogo.interno;

import com.biblioteca.catalogo.LibroNoEncontradoException;
import com.biblioteca.comun.seguridad.RespuestasErrorSeguridad;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Errores de la API interna en ProblemDetail con código, como el resto de servicios (§6.3). */
@RestControllerAdvice(basePackageClasses = {CatalogoInternoExceptionHandler.class,
    com.biblioteca.catalogo.importacion.ImportacionInternaController.class})
public class CatalogoInternoExceptionHandler {

    /** Libro inexistente: 404. */
    @ExceptionHandler(LibroNoEncontradoException.class)
    public ProblemDetail noEncontrado(LibroNoEncontradoException ex, HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.NOT_FOUND, "LIBRO_NO_ENCONTRADO", ex.getMessage(),
            request.getRequestURI());
    }

    /** Petición mal formada: 400 {@code DATOS_NO_VALIDOS}. */
    @ExceptionHandler({MethodArgumentNotValidException.class, HandlerMethodValidationException.class,
        HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
        ConstraintViolationException.class})
    public ProblemDetail datosNoValidos(Exception ex, HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.BAD_REQUEST, "DATOS_NO_VALIDOS", "Datos no válidos.",
            request.getRequestURI());
    }
}
