package com.biblioteca.comun.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class JwtServiceUnitTests {

    private static final Instant AHORA = Instant.parse("2026-12-06T10:00:00Z");

    private JwtService servicio(Instant instante) {
        return new JwtService(Pruebas.propiedades(), Clock.fixed(instante, ZoneOffset.UTC));
    }

    @Test
    void emiteYValidaTokenConTodosLosClaims() {
        JwtService jwt = servicio(AHORA);
        String token = jwt.emitir(Pruebas.ana());

        TokenValidado validado = jwt.validar(token).orElseThrow();

        assertThat(validado.usuario()).isEqualTo(Pruebas.ana());
        assertThat(validado.jti()).isNotBlank();
        assertThat(validado.expiracion()).isEqualTo(AHORA.plus(Duration.ofMinutes(30)));
        assertThat(jwt.expiracion()).isEqualTo(Duration.ofMinutes(30));
        String claims = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        assertThat(claims).contains("\"sub\":\"7\"", "\"email\":\"ana@example.com\"", "\"nombre\":\"Ana\"",
            "\"rol\":\"STUDENT\"", "\"iat\"", "\"exp\"", "\"iss\":\"biblioteca-virtual\"");
        String cabecera = new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);
        assertThat(cabecera).contains("\"alg\":\"HS256\"");
    }

    @Test
    void cadaTokenTieneIdentificadorPropio() {
        JwtService jwt = servicio(AHORA);
        assertThat(jwt.validar(jwt.emitir(Pruebas.ana())).orElseThrow().jti())
            .isNotEqualTo(jwt.validar(jwt.emitir(Pruebas.ana())).orElseThrow().jti());
    }

    @Test
    void rechazaTokenCaducado() {
        String token = servicio(AHORA).emitir(Pruebas.ana());
        assertThat(servicio(AHORA.plus(Duration.ofMinutes(29))).validar(token)).isPresent();
        assertThat(servicio(AHORA.plus(Duration.ofMinutes(30)).plusSeconds(1)).validar(token)).isEmpty();
    }

    @Test
    void rechazaFirmaDeOtroSecreto() {
        JwtService otro = new JwtService(Pruebas.propiedades("otro-secreto-distinto-de-mas-de-32-bytes!!"),
            Clock.fixed(AHORA, ZoneOffset.UTC));
        assertThat(servicio(AHORA).validar(otro.emitir(Pruebas.ana()))).isEmpty();
    }

    @Test
    void rechazaTokenManipulado() {
        JwtService jwt = servicio(AHORA);
        String[] partes = jwt.emitir(Pruebas.ana()).split("\\.");
        String claims = new String(Base64.getUrlDecoder().decode(partes[1]), StandardCharsets.UTF_8)
            .replace("STUDENT", "ADMIN");
        String manipulado = partes[0] + "." + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(claims.getBytes(StandardCharsets.UTF_8)) + "." + partes[2];
        assertThat(jwt.validar(manipulado)).isEmpty();
    }

    @Test
    void rechazaTokenSinFirmaOEmisorDistinto() {
        JwtService jwt = servicio(AHORA);
        String[] partes = jwt.emitir(Pruebas.ana()).split("\\.");
        String sinFirma = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8)) + "." + partes[1] + ".";
        assertThat(jwt.validar(sinFirma)).isEmpty();

        SeguridadProperties otroEmisor = Pruebas.propiedades();
        otroEmisor.getJwt().setEmisor("otro-sistema");
        String ajeno = new JwtService(otroEmisor, Clock.fixed(AHORA, ZoneOffset.UTC)).emitir(Pruebas.ana());
        assertThat(jwt.validar(ajeno)).isEmpty();
    }

    @Test
    void rechazaValoresVaciosOMalFormados() {
        JwtService jwt = servicio(AHORA);
        assertThat(jwt.validar(null)).isEmpty();
        assertThat(jwt.validar("  ")).isEmpty();
        assertThat(jwt.validar("no-es-un-jwt")).isEmpty();
    }

    @Test
    void rechazaTokenFirmadoSinClaimsObligatorios() {
        JwtService jwt = servicio(AHORA);
        String sinRol = jwt.emitir(new UsuarioAutenticado() {
            public long getId() { return 7; }
            public String getEmail() { return "ana@example.com"; }
            public String getNombre() { return "Ana"; }
            public String getRol() { return " "; }
        });
        String subInvalido = jwt.emitir(new UsuarioAutenticado() {
            public long getId() { return 0; }
            public String getEmail() { return "ana@example.com"; }
            public String getNombre() { return "Ana"; }
            public String getRol() { return "STUDENT"; }
        });
        assertThat(jwt.validar(sinRol)).isEmpty();
        assertThat(jwt.validar(subInvalido)).isEmpty();
    }

    @Test
    void fallaAlArrancarConSecretoCortoOAusente() {
        assertThatThrownBy(() -> new JwtService(Pruebas.propiedades("corto")))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> new JwtService(Pruebas.propiedades(null)))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService(Pruebas.propiedades("1234567890123456789012345678901")))
            .isInstanceOf(IllegalStateException.class);
        assertThat(new JwtService(Pruebas.propiedades("12345678901234567890123456789012"))).isNotNull();
    }

    @Test
    void fallaConExpiracionNoPositiva() {
        SeguridadProperties cero = Pruebas.propiedades();
        cero.getJwt().setExpiracion(Duration.ZERO);
        assertThatThrownBy(() -> new JwtService(cero)).isInstanceOf(IllegalStateException.class);
        SeguridadProperties negativa = Pruebas.propiedades();
        negativa.getJwt().setExpiracion(Duration.ofMinutes(-1));
        assertThatThrownBy(() -> new JwtService(negativa)).isInstanceOf(IllegalStateException.class);
        SeguridadProperties nula = Pruebas.propiedades();
        nula.getJwt().setExpiracion(null);
        assertThatThrownBy(() -> new JwtService(nula)).isInstanceOf(IllegalStateException.class);
    }
}
