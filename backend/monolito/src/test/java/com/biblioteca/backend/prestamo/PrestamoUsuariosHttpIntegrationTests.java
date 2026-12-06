package com.biblioteca.backend.prestamo;

import com.biblioteca.backend.BackendApplication;
import com.biblioteca.backend.catalogo.Ejemplar;
import com.biblioteca.backend.catalogo.EjemplarRepository;
import com.biblioteca.backend.catalogo.Libro;
import com.biblioteca.backend.catalogo.LibroRepository;
import com.biblioteca.backend.espera.SolicitudEspera;
import com.biblioteca.backend.espera.SolicitudEsperaRepository;
import com.biblioteca.backend.usuarios.UsuariosFalsoHttp;
import com.biblioteca.backend.usuarios.UsuariosFalsoHttp.Respuesta;
import com.biblioteca.comun.seguridad.JwtService;
import com.biblioteca.comun.seguridad.UsuarioToken;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Préstamos → Usuarios por HTTP real (cliente RestClient con timeouts) contra un servidor simulado:
 * respuesta correcta, usuario inexistente o inactivo, y Usuarios lento o caído (503 sin cambios en
 * la base de datos, también cuando la devolución tiene cola FIFO).
 */
@SpringBootTest(classes = BackendApplication.class, properties = {
    "pruebas.usuarios-falsos=false",
    "servicios.usuarios.timeout-lectura=500ms"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PrestamoUsuariosHttpIntegrationTests {

    static final UsuariosFalsoHttp USUARIOS = arrancar();

    static UsuariosFalsoHttp arrancar() {
        try {
            return new UsuariosFalsoHttp();
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @DynamicPropertySource
    static void urlUsuarios(DynamicPropertyRegistry registro) {
        registro.add("servicios.usuarios.url", USUARIOS::url);
    }

    @AfterAll
    static void parar() {
        USUARIOS.close();
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired LibroRepository libros;
    @Autowired EjemplarRepository ejemplares;
    @Autowired PrestamoRepository prestamos;
    @Autowired SolicitudEsperaRepository solicitudes;
    @Autowired JdbcTemplate jdbc;

    private final List<Long> librosCreados = new ArrayList<>();

    @AfterEach
    void limpiar() {
        for (Long libro : librosCreados) {
            jdbc.update("DELETE FROM solicitudes_espera WHERE libro_id = ?", libro);
            jdbc.update("DELETE FROM prestamos WHERE ejemplar_id IN (SELECT id FROM ejemplares WHERE libro_id = ?)", libro);
            jdbc.update("DELETE FROM ejemplares WHERE libro_id = ?", libro);
            jdbc.update("DELETE FROM libros WHERE id = ?", libro);
        }
    }

    private Ejemplar ejemplar() {
        Libro libro = libros.saveAndFlush(new Libro(null, "HTTP Usuarios", "Autor", null, "Pruebas", 2020));
        librosCreados.add(libro.getId());
        return ejemplares.saveAndFlush(new Ejemplar(libro, "HTTP-" + UUID.randomUUID()));
    }

    private Cookie sesion(long id) {
        return new Cookie("BIBLIOTECA_TOKEN",
            jwt.emitir(new UsuarioToken(id, "u" + id + "@example.com", "Usuario", "STUDENT")));
    }

    private ResultActions pedir(long usuario, long libro) throws Exception {
        return mvc.perform(post("/api/prestamos").cookie(sesion(usuario)).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"libroId\":" + libro + "}"));
    }

    private static Respuesta estudiante(long id, boolean activo) {
        return Respuesta.json("{\"id\":" + id + ",\"activo\":" + activo + ",\"rol\":\"STUDENT\"}");
    }

    private long prestamosDelLibro(long libro) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM prestamos p JOIN ejemplares e ON e.id = p.ejemplar_id "
            + "WHERE e.libro_id = ?", Long.class, libro);
    }

    private String estadoEjemplar(long ejemplar) {
        return jdbc.queryForObject("SELECT estado FROM ejemplares WHERE id = ?", String.class, ejemplar);
    }

    @Test
    void prestamoConsultaElEstadoAUsuariosConElTokenInterno() throws Exception {
        Ejemplar ejemplar = ejemplar();
        USUARIOS.responder(p -> estudiante(501, true));

        pedir(501, ejemplar.getLibro().getId()).andExpect(status().isCreated());

        assertEquals(1, prestamosDelLibro(ejemplar.getLibro().getId()));
        var peticion = USUARIOS.recibidas().getFirst();
        assertEquals("/internal/usuarios/501/estado", peticion.ruta());
        assertEquals("token-interno-de-pruebas", peticion.token());
    }

    @Test
    void peticionesAutenticadasNoBorranNiRotanLaCookieCsrfDeUsuarios() throws Exception {
        // Con JWT sin sesión, una petición autenticada no es un "login": la cookie XSRF-TOKEN que
        // creó Usuarios debe seguir valiendo para la siguiente escritura (antes se borraba).
        Ejemplar ejemplar = ejemplar();
        USUARIOS.responder(p -> estudiante(511, true));
        var csrf = com.biblioteca.backend.usuarios.CsrfComoUsuarios.generar();
        mvc.perform(get("/api/libros").cookie(sesion(511), csrf.cookie()))
            .andExpect(status().isOk())
            .andExpect(cookie().doesNotExist("XSRF-TOKEN"));
        mvc.perform(get("/api/prestamos/mios").cookie(sesion(511), csrf.cookie()))
            .andExpect(status().isOk())
            .andExpect(cookie().doesNotExist("XSRF-TOKEN"));
        mvc.perform(post("/api/prestamos").cookie(sesion(511), csrf.cookie()).header("X-CSRF-TOKEN", csrf.cabecera())
                .contentType(MediaType.APPLICATION_JSON).content("{\"libroId\":" + ejemplar.getLibro().getId() + "}"))
            .andExpect(status().isCreated())
            .andExpect(cookie().doesNotExist("XSRF-TOKEN"));
    }

    @Test
    void usuarioQueNoExisteEnUsuariosRecibe403SinPrestamo() throws Exception {
        Ejemplar ejemplar = ejemplar();
        USUARIOS.responder(p -> Respuesta.estado(404));

        pedir(502, ejemplar.getLibro().getId())
            .andExpect(status().isForbidden())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.codigo").value("USUARIO_NO_VALIDO"));

        assertEquals(0, prestamosDelLibro(ejemplar.getLibro().getId()));
        assertEquals("DISPONIBLE", estadoEjemplar(ejemplar.getId()));
    }

    @Test
    void estudianteInactivoNoPuedeApuntarseALaEspera() throws Exception {
        Ejemplar ejemplar = ejemplar();
        ejemplar.prestar();
        ejemplares.saveAndFlush(ejemplar);
        USUARIOS.responder(p -> estudiante(503, false));

        mvc.perform(post("/api/espera").cookie(sesion(503)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"libroId\":" + ejemplar.getLibro().getId() + "}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("ESTUDIANTE_INACTIVO"));
    }

    @Test
    void usuariosLentoDevuelve503YNoSeGuardaNada() throws Exception {
        Ejemplar ejemplar = ejemplar();
        USUARIOS.responder(p -> Respuesta.lenta(2_000));

        pedir(504, ejemplar.getLibro().getId())
            .andExpect(status().isServiceUnavailable())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.codigo").value("SERVICIO_NO_DISPONIBLE"))
            .andExpect(jsonPath("$.servicio").value("usuarios"));

        assertEquals(0, prestamosDelLibro(ejemplar.getLibro().getId()));
        assertEquals("DISPONIBLE", estadoEjemplar(ejemplar.getId()));
    }

    @Test
    void usuariosConErrorEnRenovacionDevuelve503() throws Exception {
        Ejemplar ejemplar = ejemplar();
        ejemplar.prestar();
        ejemplares.saveAndFlush(ejemplar);
        Prestamo prestamo = prestamos.saveAndFlush(new Prestamo(ejemplar, 505L));
        USUARIOS.responder(p -> Respuesta.estado(500));

        mvc.perform(post("/api/prestamos/" + prestamo.getId() + "/renovacion").cookie(sesion(505)).with(csrf()))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.codigo").value("SERVICIO_NO_DISPONIBLE"));

        assertEquals(0, prestamos.findById(prestamo.getId()).orElseThrow().getNumeroRenovaciones());
    }

    @Test
    void devolucionConColaYUsuariosCaidoSeRevierteEntera() throws Exception {
        Ejemplar ejemplar = ejemplar();
        ejemplar.prestar();
        ejemplares.saveAndFlush(ejemplar);
        Prestamo prestamo = prestamos.saveAndFlush(new Prestamo(ejemplar, 506L));
        SolicitudEspera solicitud = solicitudes.saveAndFlush(new SolicitudEspera(ejemplar.getLibro(), 507L));
        USUARIOS.responder(p -> Respuesta.lenta(2_000));

        mvc.perform(post("/api/prestamos/" + prestamo.getId() + "/devolucion").cookie(sesion(506)).with(csrf()))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.codigo").value("SERVICIO_NO_DISPONIBLE"));

        // Nada cambia: el préstamo sigue activo, el ejemplar prestado y la solicitud pendiente.
        assertEquals(EstadoPrestamo.ACTIVO, prestamos.findById(prestamo.getId()).orElseThrow().getEstado());
        assertEquals("PRESTADO", estadoEjemplar(ejemplar.getId()));
        assertEquals("PENDIENTE", jdbc.queryForObject("SELECT estado FROM solicitudes_espera WHERE id = ?",
            String.class, solicitud.getId()));
        assertEquals(1, prestamosDelLibro(ejemplar.getLibro().getId()));
        assertEquals("/internal/usuarios/estado", USUARIOS.recibidas().getFirst().ruta());
    }

    @Test
    void devolucionConColaAsignaAlEstudianteQueUsuariosDaComoElegible() throws Exception {
        Ejemplar ejemplar = ejemplar();
        ejemplar.prestar();
        ejemplares.saveAndFlush(ejemplar);
        Prestamo prestamo = prestamos.saveAndFlush(new Prestamo(ejemplar, 508L));
        SolicitudEspera inactivo = solicitudes.saveAndFlush(new SolicitudEspera(ejemplar.getLibro(), 509L));
        SolicitudEspera elegible = solicitudes.saveAndFlush(new SolicitudEspera(ejemplar.getLibro(), 510L));
        USUARIOS.responder(p -> Respuesta.json(
            "[{\"id\":509,\"activo\":false,\"rol\":\"STUDENT\"},{\"id\":510,\"activo\":true,\"rol\":\"STUDENT\"}]"));

        mvc.perform(post("/api/prestamos/" + prestamo.getId() + "/devolucion").cookie(sesion(508)).with(csrf()))
            .andExpect(status().isOk());

        assertEquals("{\"ids\":[509,510]}", USUARIOS.recibidas().getFirst().cuerpo());
        assertEquals("PENDIENTE", jdbc.queryForObject("SELECT estado FROM solicitudes_espera WHERE id = ?",
            String.class, inactivo.getId()));
        assertEquals("ASIGNADA", jdbc.queryForObject("SELECT estado FROM solicitudes_espera WHERE id = ?",
            String.class, elegible.getId()));
        assertEquals(1, prestamos.countByUsuarioIdAndEstado(510L, EstadoPrestamo.ACTIVO));
    }
}
