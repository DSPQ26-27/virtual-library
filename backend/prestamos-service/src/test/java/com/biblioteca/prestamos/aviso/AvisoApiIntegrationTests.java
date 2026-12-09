package com.biblioteca.prestamos.aviso;

import com.biblioteca.prestamos.prestamo.*;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.*;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Conserva la conexión creadora de H2 cuando otras suites reinician su contexto con @DirtiesContext.
@SpringBootTest(properties = "pruebas.contexto=avisos-api")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class AvisoApiIntegrationTests {
    static final String BASE = "/api/avisos";
    static final LocalDateTime FECHA = LocalDateTime.of(2026, 12, 1, 10, 0);
    @Autowired MockMvc mvc;
    @Autowired AvisoRepository avisos;
    @Autowired PrestamoRepository prestamos;
    @Autowired EjemplarCirculacionRepository copias;
    @Autowired CirculacionDePrueba datos;
    @Autowired UsuariosFalsos usuarios;
    @Autowired EntityManager em;
    EstadoUsuario ana, luis, sinAvisos;
    Aviso antiguo, pendiente, reciente, ajeno, ajenoLeido;

    @BeforeEach void preparar() {
        ana = usuarios.estudiante(); luis = usuarios.estudiante(); sinAvisos = usuarios.estudiante();
        Prestamo propio = prestamo(ana), otro = prestamo(luis);
        antiguo = crear(propio, TipoAviso.PRESTAMO_REALIZADO, FECHA, true);
        pendiente = crear(propio, TipoAviso.VENCIMIENTO_PROXIMO, FECHA.plusDays(1), false);
        reciente = crear(propio, TipoAviso.RESERVA_DISPONIBLE, FECHA.plusDays(1), false);
        ajeno = crear(otro, TipoAviso.PRESTAMO_REALIZADO, FECHA, false);
        ajenoLeido = crear(otro, TipoAviso.VENCIMIENTO_PROXIMO, FECHA.plusDays(1), true);
    }
    private Prestamo prestamo(EstadoUsuario cuenta) {
        long libro = datos.libro("API avisos", "API-" + UUID.randomUUID()).id();
        long copia = datos.copias(libro).getFirst(); datos.marcarPrestada(copia);
        return prestamos.saveAndFlush(new Prestamo(copias.findById(copia).orElseThrow(), cuenta.id()));
    }
    private Aviso crear(Prestamo p, TipoAviso tipo, LocalDateTime fecha, boolean leido) {
        Aviso aviso = new Aviso(p, tipo, "Mensaje " + tipo, fecha);
        if (leido) aviso.marcarLeido();
        return avisos.saveAndFlush(aviso);
    }
    private MockHttpServletRequestBuilder escritura(String ruta, EstadoUsuario cuenta) {
        var csrf = CsrfComoUsuarios.generar();
        var peticion = patch(ruta).cookie(csrf.cookie()).header("X-CSRF-TOKEN", csrf.cabecera());
        if (cuenta != null) peticion.cookie(usuarios.sesion(cuenta));
        return peticion;
    }
    private boolean leido(Aviso aviso) {
        em.flush(); em.clear(); return avisos.findById(aviso.getId()).orElseThrow().isLeido();
    }

    @Test void listaSoloLosPropiosConOrdenEstableYCamposPublicos() throws Exception {
        mvc.perform(get(BASE).cookie(usuarios.sesion(ana))).andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(3)))
            .andExpect(jsonPath("$[0].id").value(reciente.getId()))
            .andExpect(jsonPath("$[1].id").value(pendiente.getId()))
            .andExpect(jsonPath("$[2].id").value(antiguo.getId()))
            .andExpect(jsonPath("$[0].prestamoId").value(reciente.getPrestamoId()))
            .andExpect(jsonPath("$[0].tipo").value("RESERVA_DISPONIBLE"))
            .andExpect(jsonPath("$[0].mensaje").value(reciente.getMensaje()))
            .andExpect(jsonPath("$[0].fecha").value("2026-12-02T10:00:00"))
            .andExpect(jsonPath("$[0].leido").value(false))
            .andExpect(jsonPath("$[2].leido").value(true))
            .andExpect(jsonPath("$[0].destinatarioId").doesNotExist())
            .andExpect(jsonPath("$[0].claveEvento").doesNotExist());
    }

    @Test void devuelveUnaListaVaciaSinAvisos() throws Exception {
        mvc.perform(get(BASE).cookie(usuarios.sesion(sinAvisos)))
            .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test void laIdentidadNoSePuedeSustituirMedianteParametros() throws Exception {
        mvc.perform(get(BASE).cookie(usuarios.sesion(ana)).param("destinatarioId", Long.toString(luis.id())).param("usuarioId", Long.toString(luis.id())))
            .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(3)))
            .andExpect(jsonPath("$[*].id", containsInAnyOrder(reciente.getId().intValue(), pendiente.getId().intValue(), antiguo.getId().intValue())));
    }

    @Test void marcarUnoEsIdempotenteYPreservaLosDemasDatosYAvisos() throws Exception {
        for (int intento = 0; intento < 2; intento++)
            mvc.perform(escritura(BASE + "/" + pendiente.getId() + "/leido", ana))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        assertTrue(leido(pendiente)); assertFalse(leido(reciente)); assertFalse(leido(ajeno));
        Aviso guardado = avisos.findById(pendiente.getId()).orElseThrow();
        assertEquals(pendiente.getMensaje(), guardado.getMensaje()); assertEquals(pendiente.getFecha(), guardado.getFecha());
        assertEquals(pendiente.getPrestamoId(), guardado.getPrestamoId());
    }

    @Test void marcarTodosSoloAfectaAlEstudianteDeLaSesionAunqueElCuerpoIndiqueOtro() throws Exception {
        for (int intento = 0; intento < 2; intento++)
            mvc.perform(escritura(BASE + "/leidos", ana).param("destinatarioId", Long.toString(luis.id()))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"destinatarioId\":" + luis.id() + "}"))
                .andExpect(status().isNoContent());
        for (Aviso propio : List.of(antiguo, pendiente, reciente)) assertTrue(leido(propio));
        assertFalse(leido(ajeno)); assertTrue(leido(ajenoLeido));
    }

    @Test void marcarTodosSinAvisosTambienEsCorrecto() throws Exception {
        mvc.perform(escritura(BASE + "/leidos", sinAvisos)).andExpect(status().isNoContent());
        assertFalse(leido(pendiente)); assertFalse(leido(ajeno));
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void avisoAjenoOInexistenteDevuelvenElMismo404SinModificarDatos(boolean existe) throws Exception {
        long id = existe ? ajeno.getId() : Long.MAX_VALUE;
        mvc.perform(escritura(BASE + "/" + id + "/leido", ana).param("destinatarioId", Long.toString(luis.id())))
            .andExpect(status().isNotFound()).andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.codigo").value("AVISO_NO_ENCONTRADO"))
            .andExpect(jsonPath("$.message").value("El aviso no existe."));
        assertFalse(leido(ajeno)); assertFalse(leido(pendiente));
    }

    @Test void idNoNumericoDevuelve400() throws Exception {
        mvc.perform(escritura(BASE + "/invalido/leido", ana)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.codigo").value("DATOS_NO_VALIDOS"));
    }

    @Test void sinSesionNingunEndpointEsAccesible() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("Location"));
        for (String ruta : List.of(BASE + "/" + pendiente.getId() + "/leido", BASE + "/leidos"))
            mvc.perform(escritura(ruta, null)).andExpect(status().isUnauthorized());
        assertFalse(leido(pendiente));
    }

    @ParameterizedTest @ValueSource(strings = {"LIBRARIAN", "ADMIN"})
    void otrosRolesNoPuedenConsultarNiMarcarAvisos(String rol) throws Exception {
        var personal = usuarios.crear(rol, true);
        mvc.perform(get(BASE).cookie(usuarios.sesion(personal))).andExpect(status().isForbidden());
        for (String ruta : List.of(BASE + "/" + pendiente.getId() + "/leido", BASE + "/leidos"))
            mvc.perform(escritura(ruta, personal)).andExpect(status().isForbidden());
        assertFalse(leido(pendiente));
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void marcarUnoOTodosExigeCsrfValido(boolean todos) throws Exception {
        String ruta = todos ? BASE + "/leidos" : BASE + "/" + pendiente.getId() + "/leido";
        mvc.perform(patch(ruta).cookie(usuarios.sesion(ana))).andExpect(status().isForbidden());
        mvc.perform(patch(ruta).cookie(usuarios.sesion(ana), new Cookie("XSRF-TOKEN", "cookie"))
            .header("X-CSRF-TOKEN", "incorrecto")).andExpect(status().isForbidden());
        assertFalse(leido(pendiente));
    }

    @Test void unaCookieManipuladaNoPermiteConsultarNiModificar() throws Exception {
        var invalida = new Cookie("BIBLIOTECA_TOKEN", "jwt-manipulado");
        mvc.perform(get(BASE).cookie(invalida)).andExpect(status().isUnauthorized());
        mvc.perform(escritura(BASE + "/leidos", null).cookie(invalida)).andExpect(status().isUnauthorized());
        assertFalse(leido(pendiente));
    }

    @Test void openApiDocumentaOperacionesPermisosCsrfYErrores() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['/api/avisos'].get.responses['200']").exists())
            .andExpect(jsonPath("$.paths['/api/avisos'].get.responses['401'].content['application/problem+json'].schema").exists())
            .andExpect(jsonPath("$.paths['/api/avisos'].get.parameters").doesNotExist())
            .andExpect(jsonPath("$.paths['/api/avisos/{id}/leido'].patch.responses['404']").exists())
            .andExpect(jsonPath("$.paths['/api/avisos/{id}/leido'].patch.responses['403']").exists())
            .andExpect(jsonPath("$.paths['/api/avisos/leidos'].patch.responses['204']").exists())
            .andExpect(jsonPath("$.paths['/api/avisos/leidos'].patch.parameters[?(@.name == 'X-CSRF-TOKEN')]").isNotEmpty())
            .andExpect(jsonPath("$.components.schemas.AvisoResponse.properties.leido").exists())
            .andExpect(jsonPath("$.components.schemas.AvisoResponse.properties.claveEvento").doesNotExist());
    }
}
