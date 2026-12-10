package com.biblioteca.usuarios.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** POST /api/auth/register: alta anónima de estudiantes (US01, #22). */
@RestController
@RequestMapping("/api/auth")
public class RegistrationController {
    private final RegistrationService registrationService;

    public RegistrationController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    /**
     * {@code POST /api/auth/register}: crea una cuenta de estudiante. Responde 201; 400 si los datos no
     * son válidos; 409 si el correo ya está registrado.
     */
    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
        RegisterResponse created = registrationService.register(request);
        // 201 Created; no se inicia sesión automáticamente (lo indica el contrato).
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
