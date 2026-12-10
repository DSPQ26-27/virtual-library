package com.biblioteca.usuarios.auth;

import com.biblioteca.comun.seguridad.CookieJwt;
import com.biblioteca.comun.seguridad.JwtService;
import com.biblioteca.comun.seguridad.TokensRevocados;
import com.biblioteca.comun.seguridad.UsuarioAutenticado;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * Autenticación, en {@code /api/auth}: token CSRF, login, usuario actual y logout.
 * La sesión es un JWT en la cookie HttpOnly {@code BIBLIOTECA_TOKEN}; el servidor no guarda sesión.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final CookieJwt cookieJwt;
    private final TokensRevocados tokensRevocados;
    private final CsrfTokenRepository csrfTokenRepository;
    private final CsrfAuthenticationStrategy csrfStrategy;

    public AuthController(AuthenticationManager authenticationManager,
                          JwtService jwtService,
                          CookieJwt cookieJwt,
                          TokensRevocados tokensRevocados,
                          CsrfTokenRepository csrfTokenRepository) {
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.cookieJwt = cookieJwt;
        this.tokensRevocados = tokensRevocados;
        this.csrfTokenRepository = csrfTokenRepository;
        this.csrfStrategy = new CsrfAuthenticationStrategy(csrfTokenRepository);
    }

    /**
     * {@code GET /api/auth/csrf}: público; crea la cookie XSRF-TOKEN y devuelve el token para la cabecera X-CSRF-TOKEN.
     */
    @GetMapping("/csrf")
    public CsrfResponse csrf(CsrfToken token) {
        return new CsrfResponse(token.getHeaderName(), token.getToken());
    }

/**
 * {@code POST /api/auth/login}: comprueba correo y contraseña, renueva el token CSRF y deja el JWT en
 * la cookie. Responde 200 con el usuario; 401 si las credenciales no son válidas o la cuenta está inactiva.
 */
@PostMapping("/login")
public UserResponse login(
        @Valid @RequestBody LoginRequest body,

        @Parameter(
            description = "Token CSRF obtenido de GET /api/auth/csrf",
            required = true
        )
        @RequestHeader("X-CSRF-TOKEN") String csrfToken,

        HttpServletRequest request,
        HttpServletResponse response) {

    // 1. Autenticar al usuario con email y contraseña
    var authentication = authenticationManager.authenticate(
        UsernamePasswordAuthenticationToken.unauthenticated(
            body.email(),
            body.password()
        )
    );

    LibraryUserDetails usuario = (LibraryUserDetails) authentication.getPrincipal();

    // 2. Renovar el token CSRF: el anterior deja de ser válido tras el login
    csrfStrategy.onAuthentication(
        authentication,
        request,
        response
    );

    // 3. Emitir el JWT en la cookie HttpOnly (sin sesión HTTP en el servidor)
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        cookieJwt.crear(jwtService.emitir(usuario)).toString()
    );

    // 4. Devolver los datos del usuario autenticado
    return UserResponse.from(usuario);
}


    /** {@code GET /api/auth/me}: datos del usuario de la cookie JWT; 401 si no hay sesión. */
    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal UsuarioAutenticado user) {
        if (user == null) {
            throw new AuthenticationCredentialsNotFoundException("Autenticación requerida.");
        }
        return UserResponse.from(user);
    }

    /** {@code POST /api/auth/logout}: anula el JWT hasta que caduque y borra las cookies (204). */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        // Anula el JWT actual hasta su caducidad y borra las cookies de token y CSRF.
        cookieJwt.leer(request)
            .flatMap(jwtService::validar)
            .ifPresent(token -> tokensRevocados.revocar(token.jti(), token.expiracion()));
        response.addHeader(HttpHeaders.SET_COOKIE, cookieJwt.expirada().toString());
        csrfTokenRepository.saveToken(null, request, response);
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    public record LoginRequest(@NotBlank @Email @Size(max = 254) String email,
                               @NotBlank @Size(max = 1024) String password) {
        public LoginRequest {
            if (email != null) email = email.trim();
        }
    }

    public record CsrfResponse(String headerName, String token) {}

    public record UserResponse(long id, String nombre, String email, List<String> roles) {
        static UserResponse from(UsuarioAutenticado user) {
            return new UserResponse(user.getId(), user.getNombre(), user.getEmail(),
                List.of(user.getRol()));
        }
    }
}
