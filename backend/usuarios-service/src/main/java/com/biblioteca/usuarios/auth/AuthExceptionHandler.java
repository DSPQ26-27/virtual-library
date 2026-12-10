package com.biblioteca.usuarios.auth;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Errores del login con el mensaje que muestra el frontend. */
@RestControllerAdvice(assignableTypes = AuthController.class)
public class AuthExceptionHandler {
    /** Cualquier fallo de autenticación: 401 con el mismo mensaje (no revela si el correo existe). */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Map<String, String>> invalidCredentials() {
        // Misma respuesta para correo inexistente, contraseña errónea y cuenta desactivada.
        return ResponseEntity.status(401).body(Map.of("message", "Correo o contraseña incorrectos."));
    }

    /** Correo o contraseña ausentes o con formato incorrecto: 400. */
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<Map<String, String>> invalidRequest() {
        return ResponseEntity.badRequest().body(Map.of("message", "Revisa el correo y la contraseña."));
    }
}
