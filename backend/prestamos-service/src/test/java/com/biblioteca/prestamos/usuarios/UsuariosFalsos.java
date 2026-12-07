package com.biblioteca.prestamos.usuarios;

import com.biblioteca.comun.seguridad.JwtService;
import com.biblioteca.comun.seguridad.SeguridadProperties;
import com.biblioteca.comun.seguridad.UsuarioToken;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Servicio de Usuarios simulado en memoria para las pruebas de prestamos-service. Sustituye al cliente HTTP
 * real (es {@code @Primary}); se desactiva con {@code pruebas.usuarios-falsos=false} en las pruebas que
 * usan un servidor HTTP de verdad. Crea usuarios, genera su cookie JWT como lo haría el login de
 * Usuarios y puede simular una caída del servicio.
 */
@Component
@Primary
@ConditionalOnProperty(name = "pruebas.usuarios-falsos", havingValue = "true", matchIfMissing = true)
public class UsuariosFalsos implements UsuariosClient {

    private static final AtomicLong IDS = new AtomicLong(100_000);

    private final Map<Long, EstadoUsuario> usuarios = new ConcurrentHashMap<>();
    private final AtomicBoolean caido = new AtomicBoolean();
    private final AtomicLong llamadas = new AtomicLong();
    private final JwtService jwtService;
    private final String cookie;

    public UsuariosFalsos(JwtService jwtService, SeguridadProperties seguridad) {
        this.jwtService = jwtService;
        this.cookie = seguridad.getJwt().getCookie();
    }

    // --- Datos de prueba ---

    public EstadoUsuario estudiante() {
        return crear(EstadoUsuario.ROL_ESTUDIANTE, true);
    }

    public EstadoUsuario crear(String rol, boolean activo) {
        long id = IDS.incrementAndGet();
        EstadoUsuario usuario = new EstadoUsuario(id, activo, rol);
        usuarios.put(id, usuario);
        return usuario;
    }

    public EstadoUsuario desactivar(long id) {
        return usuarios.computeIfPresent(id, (clave, u) -> new EstadoUsuario(u.id(), false, u.rol()));
    }

    public void borrar(long id) {
        usuarios.remove(id);
    }

    /** Simula que el servicio de Usuarios no responde (error de conexión). */
    public void caido(boolean valor) {
        caido.set(valor);
    }

    public long llamadas() {
        return llamadas.get();
    }

    /** Cookie con un JWT válido para el usuario, igual que la que devuelve el login de Usuarios. */
    public Cookie sesion(EstadoUsuario usuario) {
        return new Cookie(cookie, jwtService.emitir(new UsuarioToken(usuario.id(),
            "usuario" + usuario.id() + "@example.com", "EstadoUsuario " + usuario.id(), usuario.rol())));
    }

    // --- UsuariosClient ---

    @Override
    public EstadoUsuario estado(long id) {
        comprobarDisponible();
        EstadoUsuario usuario = usuarios.get(id);
        if (usuario == null) {
            throw HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY,
                new byte[0], StandardCharsets.UTF_8);
        }
        return usuario;
    }

    @Override
    public List<EstadoUsuario> estados(IdsRequest ids) {
        comprobarDisponible();
        return ids.ids().stream().distinct().map(usuarios::get).filter(u -> u != null).toList();
    }

    @Override
    public List<UsuarioResumen> resumenes(IdsRequest ids) {
        comprobarDisponible();
        return ids.ids().stream().distinct().filter(usuarios::containsKey)
            .map(id -> new UsuarioResumen(id, "EstadoUsuario " + id, "usuario" + id + "@example.com")).toList();
    }

    private void comprobarDisponible() {
        llamadas.incrementAndGet();
        if (caido.get()) {
            throw new ResourceAccessException("Usuarios no disponible (simulado)");
        }
    }
}
