package com.biblioteca.prestamos.configuracion;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Errores de la configuración con el formato común (message, codigo y errors por campo) que lee el frontend. */
@RestControllerAdvice(assignableTypes = ConfiguracionPrestamosController.class)
public class ConfiguracionPrestamosExceptionHandler {

    public record ErrorResponse(String message, String codigo, Map<String, String> errors) {}

    static final String CODIGO = "CONFIGURACION_NO_VALIDA";
    private static final String MENSAJE = "Revisa la configuración de préstamos.";

    /** Valores ausentes o fuera de los límites: 400 con el motivo de cada campo. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> datosNoValidos(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return ResponseEntity.badRequest().body(new ErrorResponse(MENSAJE, CODIGO, errors));
    }

    /** Cuerpo vacío, JSON mal formado o un texto donde se esperaba un número. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> peticionNoValida() {
        return ResponseEntity.badRequest().body(new ErrorResponse(MENSAJE, CODIGO, Map.of()));
    }
}
