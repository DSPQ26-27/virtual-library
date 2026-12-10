package com.biblioteca.prestamos.config;

import com.biblioteca.comun.seguridad.SeguridadComun;
import com.biblioteca.comun.seguridad.SeguridadProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;

/**
 * Reglas de acceso del servicio de Préstamos. Valida el JWT de la cookie (no emite tokens: eso es de
 * Usuarios), exige CSRF en las escrituras públicas y el token interno en {@code /internal/**}.
 */
@Configuration
public class SecurityConfig {

    /**
     * Cadena de filtros: quién puede llamar a cada ruta. Estudiantes: pedir, devolver y renovar
     * préstamos, lista de espera y avisos; personal (LIBRARIAN y ADMIN): supervisión y estadísticas;
     * ADMIN: {@code /api/admin/**} (reglas de préstamo). Cualquier otra ruta exige estar autenticado.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SeguridadComun seguridadComun,
            CsrfTokenRepository csrfTokenRepository) throws Exception {

        // Sin sesión HTTP: autenticación con la cookie JWT y errores 401/403 en ProblemDetail
        // (librería comun-seguridad). Este servicio ya no emite tokens: login, registro y
        // /api/auth/** están en el servicio de Usuarios; aquí solo se valida el JWT (mismo JWT_SECRET).
        seguridadComun.aplicar(http);

        http
            // Protección CSRF: token en la cookie XSRF-TOKEN que crea Usuarios (GET /api/auth/csrf)
            // y cabecera X-CSRF-TOKEN. Se valida sin estado, comparando cabecera y cookie.
            .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository)
                .ignoringRequestMatchers("/internal", "/internal/**"))

            // Permisos de acceso a los endpoints
            .authorizeHttpRequests(auth -> auth

                .requestMatchers("/internal", "/internal/**").hasRole("INTERNAL")

                // Endpoints públicos: salud
                .requestMatchers(HttpMethod.GET, "/api/health", "/actuator/health", "/actuator/health/**")
                    .permitAll()

                // Swagger UI y documentación OpenAPI
                .requestMatchers(
                    "/swagger-ui.html",
                    "/swagger-ui/**",
                    "/v3/api-docs",
                    "/v3/api-docs/**",
                    "/v3/api-docs.yaml"
                ).permitAll()

                // Administración: solo administradores
                .requestMatchers("/api/admin/**")
                    .hasRole("ADMIN")

                // /api/libros/** es ahora del servicio de Catálogo (el Gateway lo enruta allí)

                // US16: las estadísticas de la biblioteca se reservan al personal.
                .requestMatchers("/api/prestamos/estadisticas", "/api/prestamos/estadisticas/**")
                    .hasAnyRole("LIBRARIAN", "ADMIN")

                // Pedir, devolver y renovar préstamos: solo estudiantes
                .requestMatchers(HttpMethod.POST, "/api/prestamos", "/api/prestamos/{id}/devolucion",
                    "/api/prestamos/{id}/renovacion")
                    .hasRole("STUDENT")

                .requestMatchers(HttpMethod.GET, "/api/prestamos/mios")
                    .hasRole("STUDENT")

                // US13: la consulta general de préstamos se reserva al personal.
                .requestMatchers(HttpMethod.GET, "/api/prestamos")
                    .hasAnyRole("LIBRARIAN", "ADMIN")

                // Lista de espera: solo estudiantes de la sesión autenticada.
                .requestMatchers("/api/espera", "/api/espera/**")
                    .hasRole("STUDENT")

                .requestMatchers("/api/avisos", "/api/avisos/**")
                    .hasRole("STUDENT")

                // Resto de endpoints
                .anyRequest()
                    .hasAnyRole("STUDENT", "LIBRARIAN", "ADMIN")
            )

            // Desactivar el formulario de login de Spring Security
            .formLogin(AbstractHttpConfigurer::disable)

            // Desactivar autenticación HTTP Basic
            .httpBasic(AbstractHttpConfigurer::disable)

            // Utilizamos nuestro propio endpoint de logout
            .logout(AbstractHttpConfigurer::disable)

            // Desactivar almacenamiento automático de peticiones
            .requestCache(AbstractHttpConfigurer::disable);

        return http.build();
    }

    /**
     * Token CSRF en la cookie XSRF-TOKEN, con el mismo nombre, ruta y cabecera que en el servicio de
     * Usuarios (el frontend lo obtiene de GET /api/auth/csrf a través del Gateway).
     */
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
