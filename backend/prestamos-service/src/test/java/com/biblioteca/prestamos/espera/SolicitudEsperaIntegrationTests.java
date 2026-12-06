package com.biblioteca.prestamos.espera;

import com.biblioteca.prestamos.catalogo.CatalogoFalso;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba.LibroPrueba;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SolicitudEsperaIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired UsuariosFalsos usuarios;
    @Autowired CirculacionDePrueba datos;
    @Autowired CatalogoFalso catalogo;
    @Autowired SolicitudEsperaRepository solicitudes;
    @Autowired SolicitudEsperaService servicio;
    @Autowired JdbcTemplate jdbc;

    @Test
    void soloPermiteCancelarSolicitudesPropiasConCsrfYConservaHistorial() throws Exception {
        EstadoUsuario usuario = estudiante();
        EstadoUsuario otro = estudiante();
        LibroPrueba libro = libro();
        var solicitud = servicio.apuntarse(usuario.id(), libro.getId());
        String ruta = "/api/espera/" + solicitud.id() + "/cancelacion";
        mvc.perform(post(ruta).cookie(usuarios.sesion(otro)).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post(ruta).cookie(usuarios.sesion(usuario)))
                .andExpect(status().isForbidden());
        mvc.perform(post(ruta).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(ruta).with(user("bibliotecario").roles("LIBRARIAN")).with(csrf()))
                .andExpect(status().isForbidden());
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(ruta).cookie(usuarios.sesion(usuario)).with(csrf()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CANCELADA"));
        }
        assertTrue(solicitudes.existsById(solicitud.id()));
        assertNotEquals(solicitud.id(), servicio.apuntarse(usuario.id(), libro.getId()).id());
    }

    @Test
    void noPermiteCancelarUnaSolicitudAsignada() throws Exception {
        EstadoUsuario usuario = estudiante();
        var solicitud = solicitudes.saveAndFlush(new SolicitudEspera(libro().getId(), usuario.id()));
        solicitud.asignar();
        solicitudes.flush();
        mvc.perform(post("/api/espera/" + solicitud.getId() + "/cancelacion")
                .cookie(usuarios.sesion(usuario)).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("SOLICITUD_ASIGNADA"));
    }
    private EstadoUsuario estudiante() {
        return usuarios.estudiante();
    }

    /** Libro en el Catálogo simulado, sin copias en circulación. */
    private LibroPrueba libro() {
        return datos.libro("Libro de prueba");
    }

    private ResultActions apuntarse(EstadoUsuario usuario, String contenido) throws Exception {
        return mvc.perform(post("/api/espera").cookie(usuarios.sesion(usuario))
                .with(csrf()).contentType("application/json").content(contenido));
    }

    @Test
    void registraSolicitudYRechazaDuplicados() throws Exception {
        EstadoUsuario usuario = estudiante();
        LibroPrueba libro = libro();
        String contenido = "{\"libroId\":" + libro.getId() + "}";
        apuntarse(usuario, contenido).andExpect(status().isCreated())
                .andExpect(jsonPath("$.libroId").value(libro.getId()))
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.fechaSolicitud").isNotEmpty());
        apuntarse(usuario, contenido).andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("SOLICITUD_DUPLICADA"));
        assertEquals(1, solicitudes.findByUsuarioIdOrderByFechaSolicitudAscIdAsc(usuario.id()).size());
    }

    @Test
    void rechazaLibroDisponibleRetiradoEInexistente() throws Exception {
        EstadoUsuario usuario = estudiante();
        LibroPrueba libro = libro();
        datos.copia(libro.getId(), UUID.randomUUID().toString());
        apuntarse(usuario, "{\"libroId\":" + libro.getId() + "}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("EJEMPLARES_DISPONIBLES"));
        datos.retirarLibro(libro.getId());
        apuntarse(usuario, "{\"libroId\":" + libro.getId() + "}").andExpect(status().isNotFound());
        apuntarse(usuario, "{\"libroId\":9223372036854775807}").andExpect(status().isNotFound());
    }

    @Test
    void validaDatosSesionRolYCsrf() throws Exception {
        EstadoUsuario usuario = estudiante();
        for (String contenido : new String[]{"{}", "{\"libroId\":0}", "{\"libroId\":-1}", "{"}) {
            apuntarse(usuario, contenido).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/espera/mias")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/espera").cookie(usuarios.sesion(usuario))
                .contentType("application/json").content("{\"libroId\":1}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/espera/mias").with(user("bibliotecario").roles("LIBRARIAN")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/espera").with(user("bibliotecario").roles("LIBRARIAN"))
                .with(csrf()).contentType("application/json").content("{\"libroId\":1}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void consultaSoloSolicitudesPropiasYOrdenaLaColaPorFechaEId() throws Exception {
        EstadoUsuario primero = estudiante();
        EstadoUsuario segundo = estudiante();
        LibroPrueba libro = libro();
        SolicitudEspera a = solicitudes.saveAndFlush(new SolicitudEspera(libro.getId(), primero.id()));
        SolicitudEspera b = solicitudes.saveAndFlush(new SolicitudEspera(libro.getId(), segundo.id()));
        jdbc.update("UPDATE solicitudes_espera SET fecha_solicitud = '2026-01-01 12:00:00' WHERE libro_id = ?",
                libro.getId());
        var cola = solicitudes.findByLibroIdAndEstadoOrderByFechaSolicitudAscIdAsc(
                libro.getId(), EstadoSolicitudEspera.PENDIENTE);
        assertEquals(a.getId(), cola.get(0).getId());
        assertEquals(b.getId(), cola.get(1).getId());
        mvc.perform(get("/api/espera/mias").cookie(usuarios.sesion(primero)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(a.getId()));
    }

    @Test
    void conCatalogoCaidoNoSePuedeApuntarYLaConsultaSaleSinTitulo() throws Exception {
        EstadoUsuario usuario = estudiante();
        LibroPrueba libro = libro();
        var solicitud = servicio.apuntarse(usuario.id(), libro.getId());
        mvc.perform(get("/api/espera/mias").cookie(usuarios.sesion(usuario)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].titulo").value("Libro de prueba"));
        catalogo.caido(true);
        try {
            apuntarse(usuario, "{\"libroId\":" + libro().getId() + "}")
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.codigo").value("SERVICIO_NO_DISPONIBLE"));
            mvc.perform(get("/api/espera/mias").cookie(usuarios.sesion(usuario)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(solicitud.id()))
                    .andExpect(jsonPath("$[0].titulo").doesNotExist());
            // Cancelar no depende de Catálogo
            mvc.perform(post("/api/espera/" + solicitud.id() + "/cancelacion")
                    .cookie(usuarios.sesion(usuario)).with(csrf()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CANCELADA"));
        } finally {
            catalogo.caido(false);
        }
    }

    @Test
    void rechazaEstudianteInactivo() throws Exception {
        EstadoUsuario usuario = estudiante();
        usuarios.desactivar(usuario.id());
        apuntarse(usuario, "{\"libroId\":" + libro().getId() + "}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("ESTUDIANTE_INACTIVO"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void dosPeticionesSimultaneasSoloCreanUnaSolicitud() throws Exception {
        EstadoUsuario usuario = estudiante();
        LibroPrueba libro = libro();
        ExecutorService ejecutor = Executors.newFixedThreadPool(2);
        CountDownLatch inicio = new CountDownLatch(1);
        Callable<Boolean> peticion = () -> {
            inicio.await();
            try {
                servicio.apuntarse(usuario.id(), libro.getId());
                return true;
            } catch (SolicitudEsperaRechazadaException ex) {
                assertEquals("SOLICITUD_DUPLICADA", ex.getCodigo());
                return false;
            }
        };
        try {
            Future<Boolean> a = ejecutor.submit(peticion);
            Future<Boolean> b = ejecutor.submit(peticion);
            inicio.countDown();
            boolean creadaA = a.get(15, TimeUnit.SECONDS);
            boolean creadaB = b.get(15, TimeUnit.SECONDS);
            assertNotEquals(creadaA, creadaB);
            assertEquals(1, solicitudes.findByUsuarioIdOrderByFechaSolicitudAscIdAsc(usuario.id()).size());
        } finally {
            ejecutor.shutdownNow();
            ejecutor.awaitTermination(15, TimeUnit.SECONDS);
            jdbc.update("DELETE FROM solicitudes_espera WHERE libro_id = ?", libro.getId());
            usuarios.borrar(usuario.id());
        }
    }
}

