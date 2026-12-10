package com.biblioteca.importacion.config;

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

/** Importaciones solo para bibliotecarios y administradores; este servicio no expone {@code /internal/**}. */
@Configuration
public class SecurityConfig {

    /**
     * Cadena de filtros: {@code /api/importaciones/**} solo para LIBRARIAN y ADMIN (con CSRF en las
     * escrituras); {@code /internal/**} se rechaza siempre.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SeguridadComun seguridadComun,
            CsrfTokenRepository csrfTokenRepository) throws Exception {

        // Sin sesión HTTP: cookie JWT y errores ProblemDetail (comun-seguridad).
        seguridadComun.aplicar(http);

        http
            // CSRF con doble envío (cookie XSRF-TOKEN de Usuarios + cabecera X-CSRF-TOKEN).
            .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository))

            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/internal", "/internal/**").denyAll()
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**",
                    "/v3/api-docs.yaml").permitAll()

                // Lanzar y consultar importaciones: bibliotecarios y administradores
                .requestMatchers("/api/importaciones", "/api/importaciones/**").hasAnyRole("LIBRARIAN", "ADMIN")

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
