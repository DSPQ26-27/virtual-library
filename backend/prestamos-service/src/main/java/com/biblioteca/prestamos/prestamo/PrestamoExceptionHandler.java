package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.catalogo.LibroNoEncontradoException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Errores de préstamos con el formato de siempre (message y errors) más un código para el frontend. */
@RestControllerAdvice(assignableTypes = PrestamoController.class)
public class PrestamoExceptionHandler {

    public record ErrorResponse(String message, String codigo, Map<String, String> errors) {}

    private static final String DATOS_NO_VALIDOS = "Revisa los datos del préstamo.";

    /** Campos que no pasan la validación: 400 con el error de cada campo. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> datosNoValidos(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return ResponseEntity.badRequest()
            .body(new ErrorResponse(DATOS_NO_VALIDOS, "DATOS_NO_VALIDOS", errors));
    }

    /** Cuerpo vacío o JSON mal formado: 400 {@code DATOS_NO_VALIDOS}. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> peticionNoValida() {
        return ResponseEntity.badRequest()
            .body(new ErrorResponse(DATOS_NO_VALIDOS, "DATOS_NO_VALIDOS", Map.of()));
    }

    /** Libro inexistente o retirado: 404 {@code LIBRO_NO_ENCONTRADO}. */
    @ExceptionHandler(LibroNoEncontradoException.class)
    public ResponseEntity<ErrorResponse> libroNoEncontrado(LibroNoEncontradoException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(new ErrorResponse(ex.getMessage(), "LIBRO_NO_ENCONTRADO", Map.of()));
    }

    /** Regla de préstamo incumplida (vencidos, límite, sin copias): 409 con su código. */
    @ExceptionHandler(PrestamoRechazadoException.class)
    public ResponseEntity<ErrorResponse> prestamoRechazado(PrestamoRechazadoException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(new ErrorResponse(ex.getMessage(), ex.getCodigo(), Map.of()));
    }

    /** Préstamo inexistente o ajeno: 404 {@code PRESTAMO_NO_ENCONTRADO}. */
    @ExceptionHandler(PrestamoNoEncontradoException.class)
    public ResponseEntity<ErrorResponse> prestamoNoEncontrado(PrestamoNoEncontradoException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(new ErrorResponse(ex.getMessage(), "PRESTAMO_NO_ENCONTRADO", Map.of()));
    }

    /** Préstamo ya devuelto: 409 {@code PRESTAMO_YA_DEVUELTO}. */
    @ExceptionHandler(PrestamoYaDevueltoException.class)
    public ResponseEntity<ErrorResponse> prestamoYaDevuelto(PrestamoYaDevueltoException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(new ErrorResponse(ex.getMessage(), "PRESTAMO_YA_DEVUELTO", Map.of()));
    }
}
