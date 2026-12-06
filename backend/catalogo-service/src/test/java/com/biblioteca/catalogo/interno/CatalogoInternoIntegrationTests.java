package com.biblioteca.catalogo.interno;

import com.biblioteca.catalogo.Ejemplar;
import com.biblioteca.catalogo.EjemplarRepository;
import com.biblioteca.catalogo.EstadoEjemplar;
import com.biblioteca.catalogo.Libro;
import com.biblioteca.catalogo.LibroRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * API interna de Catálogo (lado proveedor): réplica del estado con orden por versión (outbox de
 * Préstamos), resúmenes de libros y protección con X-Internal-Token. Los cuerpos JSON son los que
 * envía prestamos-service (CatalogoClientHttpTests y OutboxPublicadorTests).
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class CatalogoInternoIntegrationTests {

    static final String CABECERA = "X-Internal-Token";
    static final String TOKEN = "token-interno-de-pruebas";

    @Autowired MockMvc mvc;
    @Autowired LibroRepository libros;
    @Autowired EjemplarRepository ejemplares;
    @Autowired JdbcTemplate jdbc;

    Libro libro;
    long ejemplar;

    @BeforeEach
    void datos() {
        libro = libros.saveAndFlush(new Libro("978-0-00-000000-2", "Interno", "Autora", null, null, 2001));
        ejemplar = ejemplares.saveAndFlush(new Ejemplar(libro, "EJ-INTERNO")).getId();
    }

    private ResultActions avisos(String json) throws Exception {
        return mvc.perform(put("/internal/ejemplares/estado").header(CABECERA, TOKEN)
            .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private String estado() {
        return jdbc.queryForObject("SELECT estado FROM ejemplares WHERE id = ?", String.class, ejemplar);
    }

    private long version() {
        return jdbc.queryForObject("SELECT version_circulacion FROM ejemplares WHERE id = ?", Long.class, ejemplar);
    }

    @Test
    void soloSeAplicanLasVersionesMasNuevasYLosReintentosNoCambianNada() throws Exception {
        avisos("[{\"ejemplarId\":" + ejemplar + ",\"estado\":\"PRESTADO\",\"version\":3}]")
            .andExpect(status().isOk()).andExpect(jsonPath("$.aplicados").value(1));
        assertEquals("PRESTADO", estado());
        assertEquals(3, version());

        // Repetido y antiguo: no cambian la réplica
        avisos("[{\"ejemplarId\":" + ejemplar + ",\"estado\":\"PRESTADO\",\"version\":3}]")
            .andExpect(jsonPath("$.aplicados").value(0));
        avisos("[{\"ejemplarId\":" + ejemplar + ",\"estado\":\"DISPONIBLE\",\"version\":2}]")
            .andExpect(jsonPath("$.aplicados").value(0));
        assertEquals("PRESTADO", estado());

        // Lote desordenado: gana la versión mayor; los ejemplares desconocidos se ignoran
        avisos("[{\"ejemplarId\":" + ejemplar + ",\"estado\":\"DISPONIBLE\",\"version\":6},"
                + "{\"ejemplarId\":" + ejemplar + ",\"estado\":\"PRESTADO\",\"version\":5},"
                + "{\"ejemplarId\":999999999,\"estado\":\"PRESTADO\",\"version\":1}]")
            .andExpect(status().isOk());
        assertEquals("DISPONIBLE", estado());
        assertEquals(6, version());
        assertEquals(EstadoEjemplar.DISPONIBLE, ejemplares.findById(ejemplar).orElseThrow().getEstado());
    }

    @Test
    void avisosNoValidosDevuelven400SinCambios() throws Exception {
        for (String cuerpo : new String[]{"{", "{}", "[{\"ejemplarId\":1,\"estado\":\"ROTO\",\"version\":1}]",
                "[{\"ejemplarId\":1,\"estado\":\"PRESTADO\"}]", "[{\"ejemplarId\":-1,\"estado\":\"PRESTADO\",\"version\":1}]",
                "[null]"}) {
            avisos(cuerpo).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_NO_VALIDOS"));
        }
        assertEquals("DISPONIBLE", estado());
    }

    @Test
    void resumenDeUnLibroYDeVariosEnLote() throws Exception {
        mvc.perform(get("/internal/libros/{id}/resumen", libro.getId()).header(CABECERA, TOKEN))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(libro.getId()))
            .andExpect(jsonPath("$.titulo").value("Interno"))
            .andExpect(jsonPath("$.autor").value("Autora"))
            .andExpect(jsonPath("$.isbn").value("978-0-00-000000-2"))
            .andExpect(jsonPath("$.retirado").value(false));
        mvc.perform(get("/internal/libros/{id}/resumen", 999_999_999L).header(CABECERA, TOKEN))
            .andExpect(status().isNotFound())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.codigo").value("LIBRO_NO_ENCONTRADO"));

        Libro otro = libros.saveAndFlush(new Libro(null, "Retirado", "Autor", null, null, null));
        otro.retirar();
        libros.saveAndFlush(otro);
        mvc.perform(post("/internal/libros/resumen").header(CABECERA, TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + otro.getId() + "," + libro.getId() + ",999999999," + libro.getId() + "]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[0].id").value(libro.getId()))
            .andExpect(jsonPath("$[1].retirado").value(true));
        mvc.perform(post("/internal/libros/resumen").header(CABECERA, TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[]}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(post("/internal/libros/resumen").header(CABECERA, TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[null]}"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/internal/libros/abc/resumen").header(CABECERA, TOKEN)).andExpect(status().isBadRequest());
    }

    @Test
    void sinTokenOConTokenIncorrectoSeRechaza() throws Exception {
        mvc.perform(get("/internal/libros/{id}/resumen", libro.getId())).andExpect(status().isUnauthorized());
        mvc.perform(put("/internal/ejemplares/estado").header(CABECERA, "otro").contentType(MediaType.APPLICATION_JSON)
            .content("[]")).andExpect(status().isUnauthorized());
        // Una sesión de usuario no sirve: la API interna solo acepta el token de servicio
        mvc.perform(get("/internal/libros/{id}/resumen", libro.getId())
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                    .user("bibliotecaria").roles("LIBRARIAN")))
            .andExpect(status().is4xxClientError());
    }
}
