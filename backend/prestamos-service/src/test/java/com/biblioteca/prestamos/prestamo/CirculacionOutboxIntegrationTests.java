package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.espera.SolicitudEsperaService;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.ServicioNoDisponibleException;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Circulación como fuente de verdad: cada cambio de estado de una copia deja su aviso en el outbox en la
 * misma transacción (devolución, asignación FIFO, cambios internos), y si algo falla se revierten juntos.
 * Sin {@code @Transactional}: cada operación confirma o revierte de verdad.
 */
@SpringBootTest
@ActiveProfiles("test")
class CirculacionOutboxIntegrationTests {
    static final String TOKEN = "token-interno-de-pruebas";

    @Autowired PrestamoService prestamos;
    @Autowired SolicitudEsperaService espera;
    @Autowired CirculacionService circulacion;
    @Autowired UsuariosFalsos usuarios;
    @Autowired CirculacionDePrueba datos;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext contexto;
    MockMvc mvc;

    final List<Long> librosCreados = new ArrayList<>();

    @BeforeEach void preparar() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
    }

    @AfterEach void limpiar() {
        usuarios.caido(false);
        librosCreados.forEach(datos::borrar);
    }

    /** Libro con una copia; devuelve {libroId, ejemplarId}. */
    private long[] libroConUnaCopia() {
        long libro = datos.libro("Outbox").id();
        librosCreados.add(libro);
        return new long[]{libro, datos.copia(libro, "OUT-" + UUID.randomUUID())};
    }

    private Map<String, Object> copia(long ejemplarId) {
        return jdbc.queryForMap("SELECT estado, version, activo, libro_retirado FROM ejemplares_circulacion WHERE ejemplar_id = ?", ejemplarId);
    }

    private List<Map<String, Object>> eventos(long ejemplarId) {
        return jdbc.queryForList("SELECT estado, version FROM outbox_ejemplares WHERE ejemplar_id = ?", ejemplarId);
    }

    private long activos(long usuarioId) {
        return jdbc.queryForObject("SELECT count(*) FROM prestamos WHERE usuario_id = ? AND estado = 'ACTIVO'", Long.class, usuarioId);
    }

    @Test void prestarYDevolverDejanUnSoloAvisoConElUltimoEstado() {
        long[] d = libroConUnaCopia();
        EstadoUsuario ana = usuarios.estudiante();
        PrestamoResponse prestamo = prestamos.prestar(ana.id(), d[0]);
        assertEquals("PRESTADO", copia(d[1]).get("estado"));
        assertEquals(List.of(Map.of("ESTADO", "PRESTADO", "VERSION", 1L)), mayusculas(eventos(d[1])));

        prestamos.devolver(ana.id(), prestamo.id());

        assertEquals("DISPONIBLE", copia(d[1]).get("estado"));
        assertEquals(2L, ((Number) copia(d[1]).get("version")).longValue());
        // Una fila por ejemplar: el aviso pendiente se actualiza, no se acumula
        assertEquals(List.of(Map.of("ESTADO", "DISPONIBLE", "VERSION", 2L)), mayusculas(eventos(d[1])));
    }

    @Test void devolucionConColaAsignaFifoYPublicaElEstadoFinal() {
        long[] d = libroConUnaCopia();
        EstadoUsuario ana = usuarios.estudiante();
        EstadoUsuario luis = usuarios.estudiante();
        EstadoUsuario marta = usuarios.estudiante();
        PrestamoResponse prestamo = prestamos.prestar(ana.id(), d[0]);
        espera.apuntarse(luis.id(), d[0]);
        espera.apuntarse(marta.id(), d[0]);

        prestamos.devolver(ana.id(), prestamo.id());

        assertEquals(1, activos(luis.id()));
        assertEquals(0, activos(marta.id()));
        assertEquals("PRESTADO", copia(d[1]).get("estado"));
        assertEquals(3L, ((Number) copia(d[1]).get("version")).longValue());
        assertEquals(List.of(Map.of("ESTADO", "PRESTADO", "VERSION", 3L)), mayusculas(eventos(d[1])));
        assertEquals(List.of("ASIGNADA", "PENDIENTE"), jdbc.queryForList(
            "SELECT estado FROM solicitudes_espera WHERE libro_id = ? ORDER BY id", String.class, d[0]));
    }

    @Test void siUsuariosCaeDuranteLaAsignacionSeRevierteEstadoYAvisoJuntos() {
        long[] d = libroConUnaCopia();
        EstadoUsuario ana = usuarios.estudiante();
        PrestamoResponse prestamo = prestamos.prestar(ana.id(), d[0]);
        espera.apuntarse(usuarios.estudiante().id(), d[0]);
        usuarios.caido(true);

        assertThrows(ServicioNoDisponibleException.class, () -> prestamos.devolver(ana.id(), prestamo.id()));

        assertEquals(1, activos(ana.id()));
        assertEquals("PRESTADO", copia(d[1]).get("estado"));
        assertEquals(1L, ((Number) copia(d[1]).get("version")).longValue());
        assertEquals(List.of(Map.of("ESTADO", "PRESTADO", "VERSION", 1L)), mayusculas(eventos(d[1])));
    }

    @Test void libroRetiradoNoAsignaLaCopiaDevueltaALaCola() throws Exception {
        long[] d = libroConUnaCopia();
        EstadoUsuario ana = usuarios.estudiante();
        EstadoUsuario luis = usuarios.estudiante();
        PrestamoResponse prestamo = prestamos.prestar(ana.id(), d[0]);
        espera.apuntarse(luis.id(), d[0]);

        mvc.perform(put("/internal/libros/{id}/retirada", d[0]).header("X-Internal-Token", TOKEN))
            .andExpect(status().isOk()).andExpect(jsonPath("$.ejemplares").value(1));
        prestamos.devolver(ana.id(), prestamo.id());

        assertEquals(Boolean.TRUE, copia(d[1]).get("libro_retirado"));
        assertEquals("DISPONIBLE", copia(d[1]).get("estado"));
        assertEquals(0, activos(luis.id()));
        assertFalse(jdbc.queryForObject("SELECT count(*) FROM ejemplares_circulacion e WHERE e.libro_id = ? "
            + "AND e.activo AND NOT e.libro_retirado AND e.estado = 'DISPONIBLE'", Long.class, d[0]) > 0);
    }

    @Test void cambiosInternosSonIdempotentesYSoloAvisanSiCambiaElEstado() {
        long[] d = libroConUnaCopia();
        long nuevo = d[1] + 1_000_000;
        var primera = circulacion.actualizarEjemplar(nuevo, d[0], true, null, null);
        var segunda = circulacion.actualizarEjemplar(nuevo, d[0], true, null, null);
        assertEquals(primera, segunda);
        assertEquals(1, eventos(nuevo).size());

        var manual = circulacion.actualizarEjemplar(nuevo, d[0], true, "PRESTADO", null);
        assertEquals("PRESTADO", manual.estado());
        assertEquals(primera.version() + 1, manual.version());
        assertEquals(List.of(Map.of("ESTADO", "PRESTADO", "VERSION", manual.version())), mayusculas(eventos(nuevo)));

        var retirada = circulacion.actualizarEjemplar(nuevo, d[0], false, null, null);
        assertFalse(retirada.activo());
        assertEquals(manual.version(), retirada.version());
    }

    @Test void conPrestamoActivoNoSePuedeRetirarNiMarcarDisponible() throws Exception {
        long[] d = libroConUnaCopia();
        prestamos.prestar(usuarios.estudiante().id(), d[0]);
        for (String cuerpo : new String[]{
                "{\"libroId\":" + d[0] + ",\"activo\":false}",
                "{\"libroId\":" + d[0] + ",\"activo\":true,\"estado\":\"DISPONIBLE\"}"}) {
            mvc.perform(put("/internal/ejemplares/{id}", d[1]).header("X-Internal-Token", TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(CirculacionService.CON_PRESTAMO_ACTIVO));
        }
        mvc.perform(put("/internal/ejemplares/{id}", d[1]).header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"libroId\":" + d[0] + ",\"activo\":true,\"estado\":\"OTRO\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("DATOS_NO_VALIDOS"));
        assertEquals(Boolean.TRUE, copia(d[1]).get("activo"));
        assertEquals("PRESTADO", copia(d[1]).get("estado"));
        assertEquals(1L, ((Number) copia(d[1]).get("version")).longValue());
    }

    /** H2 y PostgreSQL devuelven las columnas con distinta capitalización y tipo numérico. */
    private static List<Map<String, Object>> mayusculas(List<Map<String, Object>> filas) {
        return filas.stream().map(f -> {
            Map<String, Object> m = new java.util.HashMap<>();
            f.forEach((k, v) -> m.put(k.toUpperCase(), v instanceof Number n ? n.longValue() : v));
            return m;
        }).toList();
    }
}
