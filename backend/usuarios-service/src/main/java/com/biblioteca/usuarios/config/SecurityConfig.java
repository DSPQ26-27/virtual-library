package com.biblioteca.usuarios.config;

import com.biblioteca.comun.seguridad.InternalTokenFilter;
import com.biblioteca.comun.seguridad.SeguridadComun;
import com.biblioteca.comun.seguridad.SeguridadProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Reglas de acceso del servicio de Usuarios: CSRF, login y registro públicos, administración solo
 * para ADMIN y {@code /internal/**} solo con el token interno.
 */
@Configuration
public class SecurityConfig {

    /**
     * Cadena de filtros: {@code /api/auth/csrf}, login y registro son públicos; {@code /api/usuarios/admin/**}
     * exige ADMIN; {@code /internal/**} exige el token interno; el resto, estar autenticado.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SeguridadComun seguridadComun,
            CsrfTokenRepository csrfTokenRepository) throws Exception {

        // Sin sesión HTTP: cookie JWT, token interno en /internal/** y errores ProblemDetail (comun-seguridad).
        seguridadComun.aplicar(http);

        var rutas = PathPatternRequestMatcher.withDefaults();
        http
            // CSRF con doble envío (cookie XSRF-TOKEN + cabecera X-CSRF-TOKEN). El registro es anónimo
            // y /internal/** no viene de un navegador: lo protege el token interno.
            .csrf(csrf -> csrf
                .csrfTokenRepository(csrfTokenRepository)
                .ignoringRequestMatchers(
                    rutas.matcher(HttpMethod.POST, "/api/auth/register"),
                    rutas.matcher("/internal/**")))

            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/api/auth/csrf", "/actuator/health", "/actuator/health/**")
                    .permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login").permitAll()
                .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**")
                    .permitAll()
                // API interna: solo otros servicios con X-Internal-Token (InternalTokenFilter).
                .requestMatchers("/internal/**").hasRole(InternalTokenFilter.ROL)
                .requestMatchers("/api/usuarios/admin", "/api/usuarios/admin/**").hasRole("ADMIN")
                .anyRequest().hasAnyRole("STUDENT", "LIBRARIAN", "ADMIN"))

            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable);

        return http.build();
    }

    /** Codificador BCrypt: las contraseñas se guardan como hash, nunca en claro. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Token CSRF en la cookie XSRF-TOKEN (HttpOnly, Path=/): el frontend lo obtiene de
     * GET /api/auth/csrf. Los demás servicios usan el mismo nombre de cookie y de cabecera,
     * así que validan el token sin estado compartido.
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
