package com.biblioteca.usuarios.admin;

import com.biblioteca.comun.seguridad.RespuestasErrorSeguridad;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes = AdministracionUsuariosController.class)
public class AdministracionUsuariosErrores {
    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail negocio(ResponseStatusException error, HttpServletRequest request) {
        HttpStatus estado = HttpStatus.valueOf(error.getStatusCode().value());
        String codigo = estado == HttpStatus.NOT_FOUND ? "USUARIO_NO_ENCONTRADO"
            : estado == HttpStatus.CONFLICT ? "AUTOMODIFICACION_NO_PERMITIDA" : "DATOS_NO_VALIDOS";
        return RespuestasErrorSeguridad.problema(estado, codigo, error.getReason(), request.getRequestURI());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class})
    public ProblemDetail datos(HttpServletRequest request) {
        return RespuestasErrorSeguridad.problema(HttpStatus.BAD_REQUEST, "DATOS_NO_VALIDOS",
            "Revisa los datos de la cuenta.", request.getRequestURI());
    }
}
