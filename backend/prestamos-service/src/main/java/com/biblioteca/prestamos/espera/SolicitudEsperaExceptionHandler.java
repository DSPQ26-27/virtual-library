package com.biblioteca.prestamos.espera;

import com.biblioteca.prestamos.catalogo.LibroNoEncontradoException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Errores de {@code /api/espera} con el formato común: message, codigo y errores por campo. */
@RestControllerAdvice(assignableTypes = SolicitudEsperaController.class)
public class SolicitudEsperaExceptionHandler {

    public record ErrorResponse(String message, String codigo, Map<String, String> errors) {}

    /** Solicitud inexistente o ajena: 404 {@code SOLICITUD_NO_ENCONTRADA}. */
    @ExceptionHandler(SolicitudEsperaNoEncontradaException.class)
    public ResponseEntity<ErrorResponse> solicitudNoEncontrada(SolicitudEsperaNoEncontradaException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse(ex.getMessage(), "SOLICITUD_NO_ENCONTRADA", Map.of()));
    }


    /** Regla de la lista de espera incumplida: 409 con el código de la regla. */
    @ExceptionHandler(SolicitudEsperaRechazadaException.class)
    public ResponseEntity<ErrorResponse> solicitudRechazada(SolicitudEsperaRechazadaException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse(ex.getMessage(), ex.getCodigo(), Map.of()));
    }

    /** Libro inexistente o retirado: 404 {@code LIBRO_NO_ENCONTRADO}. */
    @ExceptionHandler(LibroNoEncontradoException.class)
    public ResponseEntity<ErrorResponse> libroNoEncontrado(LibroNoEncontradoException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse(ex.getMessage(), "LIBRO_NO_ENCONTRADO", Map.of()));
    }

    /** Campos que no pasan la validación: 400 con el error de cada campo. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> datosNoValidos(MethodArgumentNotValidException ex) {
        Map<String, String> errores = new LinkedHashMap<>();
        for (var error : ex.getBindingResult().getFieldErrors()) {
            errores.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return ResponseEntity.badRequest().body(
                new ErrorResponse("Revisa los datos de la solicitud.", "DATOS_NO_VALIDOS", errores));
    }

    /** Cuerpo vacío o JSON mal formado: 400 {@code DATOS_NO_VALIDOS}. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> peticionNoValida() {
        return ResponseEntity.badRequest().body(new ErrorResponse(
                "Revisa los datos de la solicitud.", "DATOS_NO_VALIDOS", Map.of()));
    }
}
