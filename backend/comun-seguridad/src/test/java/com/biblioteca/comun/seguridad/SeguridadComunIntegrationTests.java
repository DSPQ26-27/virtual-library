package com.biblioteca.comun.seguridad;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;
import jakarta.servlet.http.Cookie;
import static org.junit.jupiter.api.Assertions.*;

/** Cadena real de Spring Security, sin base de datos ni servidor HTTP. */
class SeguridadComunIntegrationTests {
    private final WebApplicationContextRunner contexto = new WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(SeguridadComunAutoConfiguration.class))
        .withUserConfiguration(CadenaDePrueba.class)
        .withPropertyValues("seguridad.jwt.secret=" + Pruebas.SECRETO,
            "seguridad.interno.token=token-de-prueba");

    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class CadenaDePrueba {
        @Bean
        SecurityFilterChain cadena(HttpSecurity http, SeguridadComun seguridad) throws Exception {
            return seguridad.aplicar(http).authorizeHttpRequests(r -> r.anyRequest().authenticated()).build();
        }
    }

    @Test
    void peticionAnonimaDevuelve401SinCrearSesion() {
        contexto.run(ctx -> {
            var peticion = new MockHttpServletRequest("GET", "/api/libros");
            var respuesta = new MockHttpServletResponse();
            ctx.getBean(FilterChainProxy.class).doFilter(peticion, respuesta, new MockFilterChain());
            assertEquals(401, respuesta.getStatus());
            assertTrue(respuesta.getContentAsString().contains("NO_AUTENTICADO"));
            assertNull(peticion.getSession(false));
        });
    }

    @Test
    void jwtValidoPermiteElAccesoSinCrearSesion() {
        contexto.run(ctx -> {
            var peticion = new MockHttpServletRequest("GET", "/api/libros");
            String token = ctx.getBean(JwtService.class).emitir(Pruebas.ana());
            peticion.setCookies(new Cookie("BIBLIOTECA_TOKEN", token));
            var cadena = new MockFilterChain();
            ctx.getBean(FilterChainProxy.class).doFilter(peticion, new MockHttpServletResponse(), cadena);
            assertNotNull(cadena.getRequest());
            assertNull(peticion.getSession(false));
        });
    }
}
