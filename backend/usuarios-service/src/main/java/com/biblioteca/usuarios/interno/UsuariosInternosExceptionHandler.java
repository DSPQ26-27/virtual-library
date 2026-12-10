package com.biblioteca.usuarios.interno;

import com.biblioteca.comun.seguridad.RespuestasErrorSeguridad;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Errores de la API interna en ProblemDetail (RFC 9457) con el campo codigo. */
@RestControllerAdvice(assignableTypes = UsuariosInternosController.class)
public class UsuariosInternosExceptionHandler {

    /** Usuario inexistente: 404. */
    @ExceptionHandler(UsuarioNoEncontradoException.class)
    public ProblemDetail noEncontrado(UsuarioNoEncontradoException ex, HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.NOT_FOUND, "USUARIO_NO_ENCONTRADO", ex.getMessage(),
            request.getRequestURI());
    }

    /** Petición mal formada o demasiados ids: 400. */
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class})
    public ProblemDetail peticionNoValida(HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.BAD_REQUEST, "DATOS_NO_VALIDOS",
            "Petición interna no válida.", request.getRequestURI());
    }
}
