package com.biblioteca.prestamos.config;

import com.biblioteca.comun.seguridad.SeguridadComunAutoConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = SecurityConfigIntegrationTests.TestConfig.class)
@TestPropertySource(properties = "seguridad.jwt.secret=secreto-jwt-de-pruebas-solo-para-tests-0123456789")
class SecurityConfigIntegrationTests {
    @TestConfiguration
    @EnableWebMvc
    @EnableWebSecurity
    @ImportAutoConfiguration(SeguridadComunAutoConfiguration.class)
    @Import({SecurityConfig.class, TestEndpoints.class})
    static class TestConfig {}

    // Controladores de prueba: no implementan las tareas de los compañeros.
    @RestController
    @TestComponent
    static class TestEndpoints {
        @RequestMapping({"/api/health", "/actuator/health", "/api/auth/csrf", "/api/auth/login",
            "/api/libros", "/api/admin/users", "/api/espera", "/api/prestamos"})
        String endpoint() { return "ok"; }
    }

    @Autowired
    WebApplicationContext context;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void healthIsPublicAndStateless() throws Exception {
        var salud = mvc.perform(get("/api/health")).andExpect(status().isOk()).andReturn();
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertNull(salud.getRequest().getSession(false),
            "La configuración es sin estado: no se crea sesión HTTP");
    }

    @Test
    void authEndpointsAreNotServedHereAnymore() throws Exception {
        // Login, registro y CSRF son del servicio de Usuarios: aquí ya no son públicos.
        mvc.perform(get("/api/auth/csrf")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousProtectedRequestsReturnJsonWithoutRedirect() throws Exception {
        for (String path : new String[]{"/api/libros", "/api/admin/users", "/api/espera"}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"))
                .andExpect(jsonPath("$.message").value("Autenticación requerida."))
                .andExpect(header().doesNotExist("Location"));
        }
    }

    @Test
    void studentWritesRequireValidCsrf() throws Exception {
        for (String path : new String[]{"/api/prestamos", "/api/espera"}) {
            mvc.perform(post(path).with(user("student").roles("STUDENT"))).andExpect(status().isForbidden());
            mvc.perform(post(path).with(user("student").roles("STUDENT")).with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden());
            mvc.perform(post(path).with(user("student").roles("STUDENT")).with(csrf()))
                .andExpect(status().isOk());
        }
    }

    @Test
    void internalApiNeedsInternalToken() throws Exception {
        mvc.perform(get("/internal/cualquier-cosa")).andExpect(status().isUnauthorized());
    }

    @Test
    void catalogAllowsKnownRolesButRejectsUnknownRoles() throws Exception {
        for (String role : new String[]{"STUDENT", "LIBRARIAN", "ADMIN"}) {
            mvc.perform(get("/api/libros").with(user("reader").roles(role)))
                .andExpect(status().isOk());
        }
        mvc.perform(get("/api/libros").with(user("other").roles("OTHER")))
            .andExpect(status().isForbidden());
    }

    @Test
    void otherWritesRequireAKnownRoleAndCsrf() throws Exception {
        // El catálogo ya no vive aquí (catalogo-service, #102): el resto de rutas solo exige rol conocido y CSRF.
        mvc.perform(post("/api/libros").with(user("other").roles("OTHER")).with(csrf()))
            .andExpect(status().isForbidden());
        for (String role : new String[]{"STUDENT", "LIBRARIAN", "ADMIN"}) {
            mvc.perform(post("/api/libros").with(user("staff").roles(role)).with(csrf()))
                .andExpect(status().isOk());
            mvc.perform(post("/api/libros").with(user("staff").roles(role)))
                .andExpect(status().isForbidden());
        }
    }

    @Test
    void onlyAdminCanAccessAdministration() throws Exception {
        for (String role : new String[]{"STUDENT", "LIBRARIAN"}) {
            mvc.perform(get("/api/admin/users").with(user("reader").roles(role)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"))
                .andExpect(jsonPath("$.message").value("Acceso denegado."));
        }
        mvc.perform(get("/api/admin/users").with(user("admin").roles("ADMIN")))
            .andExpect(status().isOk());
    }
}
