
package com.biblioteca.prestamos.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Comprobación sencilla de que el servicio responde. */
@RestController
public class HealthController {

    /** {@code GET /api/health}: público; devuelve un texto fijo si el servicio está en marcha. */
    @GetMapping("/api/health")
    public String health() {
        return "Biblioteca Virtual API funcionando";
    }
}
