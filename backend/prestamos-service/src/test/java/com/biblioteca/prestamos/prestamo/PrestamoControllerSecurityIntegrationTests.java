package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Controladores reales y cadena de seguridad: JWT y CSRF son comprobaciones distintas. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PrestamoControllerSecurityIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired UsuariosFalsos usuarios;

    @ParameterizedTest
    @ValueSource(strings = {"/api/prestamos", "/api/prestamos/1/devolucion",
        "/api/prestamos/1/renovacion", "/api/espera"})
    void sinJwtRechazaLaOperacionAunqueElCsrfSeaValido(String ruta) throws Exception {
        mvc.perform(post(ruta).with(csrf()).contentType("application/json").content("{\"libroId\":1}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/prestamos", "/api/prestamos/1/devolucion",
        "/api/prestamos/1/renovacion", "/api/espera"})
    void rolBibliotecarioNoPuedeActuarComoEstudiante(String ruta) throws Exception {
        var bibliotecario = usuarios.crear("LIBRARIAN", true);
        try {
            mvc.perform(post(ruta).cookie(usuarios.sesion(bibliotecario)).with(csrf())
                .contentType("application/json").content("{\"libroId\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
        } finally { usuarios.borrar(bibliotecario.id()); }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/prestamos", "/api/prestamos/1/devolucion",
        "/api/prestamos/1/renovacion", "/api/espera"})
    void jwtDeEstudianteNoPermiteEscribirSinCsrf(String ruta) throws Exception {
        var estudiante = usuarios.estudiante();
        try {
            mvc.perform(post(ruta).cookie(usuarios.sesion(estudiante))
                .contentType("application/json").content("{\"libroId\":1}"))
                .andExpect(status().isForbidden());
        } finally { usuarios.borrar(estudiante.id()); }
    }
}
