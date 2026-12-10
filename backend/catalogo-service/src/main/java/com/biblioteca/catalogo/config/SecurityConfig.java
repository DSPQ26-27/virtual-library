package com.biblioteca.catalogo.config;

import com.biblioteca.comun.seguridad.InternalTokenFilter;
import com.biblioteca.comun.seguridad.SeguridadComun;
import com.biblioteca.comun.seguridad.SeguridadProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;

/** Mismas reglas que tenía el antiguo monolito para {@code /api/libros/**}; además {@code /internal/**} con el token interno. */
@Configuration
public class SecurityConfig {

    /**
     * Cadena de filtros: consultar libros y ejemplares, cualquier usuario autenticado; crear, editar y
     * retirar, solo LIBRARIAN y ADMIN (con CSRF); {@code /internal/**}, solo con el token interno.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SeguridadComun seguridadComun,
            CsrfTokenRepository csrfTokenRepository) throws Exception {

        // Sin sesión HTTP: cookie JWT, token interno en /internal/** y errores ProblemDetail (comun-seguridad).
        seguridadComun.aplicar(http);

        http
            // CSRF con doble envío (cookie XSRF-TOKEN de Usuarios + cabecera X-CSRF-TOKEN). /internal/**
            // no viene de un navegador: lo protege el token interno.
            .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository)
                .ignoringRequestMatchers("/internal", "/internal/**"))

            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/internal", "/internal/**").hasRole(InternalTokenFilter.ROL)
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**",
                    "/v3/api-docs.yaml").permitAll()

                // Consultar libros, ejemplares, categorías y materias: todos los usuarios autenticados
                .requestMatchers(HttpMethod.GET, "/api/libros", "/api/libros/**", "/api/materias", "/api/materias/**")
                    .hasAnyRole("STUDENT", "LIBRARIAN", "ADMIN")

                // Crear, editar y retirar libros y ejemplares: bibliotecarios y administradores
                .requestMatchers("/api/libros", "/api/libros/**").hasAnyRole("LIBRARIAN", "ADMIN")

                .anyRequest().denyAll())

            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable);

        return http.build();
    }

    /** Token CSRF en la cookie XSRF-TOKEN, con el mismo nombre, ruta y cabecera que en Usuarios. */
    @Bean
    public CookieCsrfTokenRepository csrfTokenRepository(SeguridadProperties seguridad) {
        CookieCsrfTokenRepository repositorio = new CookieCsrfTokenRepository();
        repositorio.setHeaderName("X-CSRF-TOKEN");
        repositorio.setCookiePath("/");
        repositorio.setCookieCustomizer(cookie -> cookie
            .sameSite("Lax")
            .secure(seguridad.getJwt().isCookieSecure()));
        return repositorio;
    }
}
