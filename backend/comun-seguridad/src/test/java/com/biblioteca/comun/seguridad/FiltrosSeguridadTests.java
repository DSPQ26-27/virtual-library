package com.biblioteca.comun.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class FiltrosSeguridadTests {

    private final SeguridadProperties propiedades = Pruebas.propiedades();
    private final JwtService jwt = new JwtService(propiedades);
    private final CookieJwt cookies = new CookieJwt(propiedades);
    private final TokensRevocados revocados = new TokensRevocadosEnMemoria();
    private final JwtCookieAuthenticationFilter filtroJwt = new JwtCookieAuthenticationFilter(jwt, cookies, revocados);
    private final InternalTokenFilter filtroInterno =
        new InternalTokenFilter("token-interno-de-pruebas", new RespuestasErrorSeguridad());

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private Authentication autenticacionTras(JwtCookieAuthenticationFilter filtro, MockHttpServletRequest peticion)
            throws Exception {
        AtomicReference<Authentication> vista = new AtomicReference<>();
        filtro.doFilter(peticion, new MockHttpServletResponse(), new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                vista.set(SecurityContextHolder.getContext().getAuthentication());
            }
        });
        return vista.get();
    }

    private MockHttpServletRequest conCookie(String valor) {
        MockHttpServletRequest peticion = new MockHttpServletRequest("GET", "/api/auth/me");
        peticion.setCookies(new Cookie("otra", "x"), new Cookie("BIBLIOTECA_TOKEN", valor));
        return peticion;
    }

    @Test
    void filtroJwtEstableceElPrincipalConRol() throws Exception {
        String token = jwt.emitir(Pruebas.ana());
        Authentication autenticacion = autenticacionTras(filtroJwt, conCookie(token));

        assertThat(autenticacion.isAuthenticated()).isTrue();
        assertThat(autenticacion.getPrincipal()).isInstanceOf(UsuarioAutenticado.class);
        UsuarioAutenticado usuario = (UsuarioAutenticado) autenticacion.getPrincipal();
        assertThat(usuario.getId()).isEqualTo(7);
        assertThat(usuario.getEmail()).isEqualTo("ana@example.com");
        assertThat(usuario.getNombre()).isEqualTo("Ana");
        assertThat(usuario.getRol()).isEqualTo("STUDENT");
        assertThat(autenticacion.getAuthorities()).extracting(GrantedAuthority::getAuthority)
            .containsExactly("ROLE_STUDENT");
        assertThat(autenticacion.getCredentials()).isNull();
        assertThat(autenticacion.getDetails()).isInstanceOf(TokenValidado.class);
    }

    @Test
    void sinCookieTokenInvalidoOCaducadoLaPeticionSigueAnonima() throws Exception {
        assertThat(autenticacionTras(filtroJwt, new MockHttpServletRequest("GET", "/api/libros"))).isNull();
        assertThat(autenticacionTras(filtroJwt, conCookie("basura"))).isNull();
        assertThat(autenticacionTras(filtroJwt, conCookie(" "))).isNull();
        String caducado = new JwtService(propiedades,
            Clock.fixed(Instant.now().minus(Duration.ofHours(2)), ZoneOffset.UTC)).emitir(Pruebas.ana());
        assertThat(autenticacionTras(filtroJwt, conCookie(caducado))).isNull();
    }

    @Test
    void tokenRevocadoNoAutentica() throws Exception {
        String token = jwt.emitir(Pruebas.ana());
        TokenValidado validado = jwt.validar(token).orElseThrow();
        revocados.revocar(validado.jti(), validado.expiracion());
        assertThat(autenticacionTras(filtroJwt, conCookie(token))).isNull();
    }

    @Test
    void tokenInternoCorrectoAutenticaComoServicio() throws Exception {
        MockHttpServletRequest peticion = new MockHttpServletRequest("GET", "/internal/usuarios/7");
        peticion.addHeader(InternalTokenFilter.CABECERA, "token-interno-de-pruebas");
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        AtomicReference<Authentication> vista = new AtomicReference<>();
        filtroInterno.doFilter(peticion, respuesta, new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                vista.set(SecurityContextHolder.getContext().getAuthentication());
            }
        });
        assertThat(respuesta.getStatus()).isEqualTo(200);
        assertThat(vista.get().getAuthorities()).extracting(GrantedAuthority::getAuthority)
            .containsExactly("ROLE_INTERNAL");
    }

    @Test
    void tokenInternoAusenteOIncorrectoDevuelve401() throws Exception {
        for (String valor : new String[]{null, "", "token-interno-de-prueba", "token-interno-de-pruebas!"}) {
            MockHttpServletRequest peticion = new MockHttpServletRequest("POST", "/internal/prestamos");
            if (valor != null) peticion.addHeader(InternalTokenFilter.CABECERA, valor);
            MockHttpServletResponse respuesta = new MockHttpServletResponse();
            MockFilterChain cadena = new MockFilterChain();
            filtroInterno.doFilter(peticion, respuesta, cadena);
            assertThat(respuesta.getStatus()).isEqualTo(401);
            assertThat(respuesta.getContentType()).startsWith("application/problem+json");
            assertThat(respuesta.getContentAsString()).contains("\"codigo\":\"NO_AUTENTICADO\"");
            assertThat(cadena.getRequest()).isNull();
        }
    }

    @Test
    void sinTokenInternoConfiguradoSeRechazaTodoInternal() throws Exception {
        InternalTokenFilter sinConfigurar = new InternalTokenFilter("", new RespuestasErrorSeguridad());
        MockHttpServletRequest peticion = new MockHttpServletRequest("GET", "/internal");
        peticion.addHeader(InternalTokenFilter.CABECERA, "");
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        sinConfigurar.doFilter(peticion, respuesta, new MockFilterChain());
        assertThat(respuesta.getStatus()).isEqualTo(401);
        InternalTokenFilter nulo = new InternalTokenFilter(null, new RespuestasErrorSeguridad());
        MockHttpServletResponse otra = new MockHttpServletResponse();
        nulo.doFilter(new MockHttpServletRequest("GET", "/internal/x"), otra, new MockFilterChain());
        assertThat(otra.getStatus()).isEqualTo(401);
    }

    @Test
    void filtroInternoNoAfectaAOtrasRutas() throws Exception {
        for (String ruta : new String[]{"/api/libros", "/internalidad", "/api/internal/x"}) {
            MockHttpServletRequest peticion = new MockHttpServletRequest("GET", ruta);
            MockHttpServletResponse respuesta = new MockHttpServletResponse();
            MockFilterChain cadena = new MockFilterChain();
            filtroInterno.doFilter(peticion, respuesta, cadena);
            assertThat(respuesta.getStatus()).isEqualTo(200);
            assertThat(cadena.getRequest()).isSameAs(peticion);
        }
    }
}
