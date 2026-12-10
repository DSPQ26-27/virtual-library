package com.biblioteca.usuarios.config;

import com.biblioteca.comun.seguridad.SeguridadComunAutoConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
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

/** Reglas de acceso del servicio de Usuarios con controladores de prueba. */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = SecurityConfigIntegrationTests.TestConfig.class)
@TestPropertySource(properties = {
    "seguridad.jwt.secret=secreto-jwt-de-pruebas-solo-para-tests-0123456789",
    "seguridad.interno.token=token-interno-de-pruebas"})
class SecurityConfigIntegrationTests {
    @TestConfiguration
    @EnableWebMvc
    @EnableWebSecurity
    @ImportAutoConfiguration(SeguridadComunAutoConfiguration.class)
    @Import({SecurityConfig.class, TestEndpoints.class})
    static class TestConfig {}

    @RestController
    @TestComponent
    static class TestEndpoints {
        @RequestMapping({"/actuator/health", "/api/auth/csrf", "/api/auth/register", "/api/auth/login",
            "/api/auth/logout", "/api/auth/me", "/internal/usuarios/estado"})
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
    void publicEndpointsAndRegistrationDoNotRequireSession() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk());
        var registro = mvc.perform(post("/api/auth/register")).andExpect(status().isOk()).andReturn();
        org.junit.jupiter.api.Assertions.assertNull(registro.getRequest().getSession(false),
            "La configuración es sin estado: no se crea sesión HTTP");
    }

    @Test
    void anonymousProtectedRequestsReturnJsonWithoutRedirect() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"))
            .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void loginAndLogoutRequireValidCsrf() throws Exception {
        for (String path : new String[]{"/api/auth/login", "/api/auth/logout"}) {
            mvc.perform(post(path)).andExpect(status().isForbidden());
            mvc.perform(post(path).with(csrf().useInvalidToken())).andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/auth/login").with(csrf())).andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout").with(user("student").roles("STUDENT")).with(csrf()))
            .andExpect(status().isOk());
    }

    @Test
    void meAcceptsKnownRolesOnly() throws Exception {
        for (String role : new String[]{"STUDENT", "LIBRARIAN", "ADMIN"}) {
            mvc.perform(get("/api/auth/me").with(user("u").roles(role))).andExpect(status().isOk());
        }
        mvc.perform(get("/api/auth/me").with(user("other").roles("OTHER")))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.codigo").value("ACCESO_DENEGADO"));
    }

    @Test
    void internalApiNeedsInternalTokenButNotCsrfNorUserRoles() throws Exception {
        mvc.perform(post("/internal/usuarios/estado")).andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/usuarios/estado").with(user("admin").roles("ADMIN")).with(csrf()))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/usuarios/estado").header("X-Internal-Token", "token-interno-de-pruebas"))
            .andExpect(status().isOk());
    }
}
