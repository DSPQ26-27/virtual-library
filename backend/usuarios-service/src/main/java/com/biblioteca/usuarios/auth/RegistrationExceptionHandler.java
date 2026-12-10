package com.biblioteca.usuarios.auth;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Formato de errores del registro según docs/contrato-registro.md. */
@RestControllerAdvice(assignableTypes = RegistrationController.class)
public class RegistrationExceptionHandler {

    public record ErrorResponse(String message, Map<String, String> errors) {}

    /** Campos que no pasan la validación: 400 con el error de cada campo. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> invalidData(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            // Un solo mensaje por campo; si está vacío, prima "es obligatorio".
            if ("NotBlank".equals(error.getCode())) {
                errors.put(error.getField(), error.getDefaultMessage());
            } else {
                errors.putIfAbsent(error.getField(), error.getDefaultMessage());
            }
        }
        return ResponseEntity.badRequest()
            .body(new ErrorResponse("Revisa los datos del formulario.", errors));
    }

    /** Cuerpo vacío o JSON mal formado: 400. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> unreadableBody() {
        // JSON mal formado: 400 sin detalles técnicos.
        return ResponseEntity.badRequest()
            .body(new ErrorResponse("Revisa los datos del formulario.", Map.of()));
    }

    /** Correo ya registrado: 409. */
    @ExceptionHandler(EmailAlreadyRegisteredException.class)
    public ResponseEntity<ErrorResponse> duplicateEmail(EmailAlreadyRegisteredException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(new ErrorResponse(ex.getMessage(),
                Map.of("email", "Este correo ya está registrado.")));
    }
}
