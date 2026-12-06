package com.biblioteca.catalogo.importacion;

import com.biblioteca.catalogo.Ejemplar;
import com.biblioteca.catalogo.EjemplarRepository;
import com.biblioteca.catalogo.Libro;
import com.biblioteca.catalogo.LibroRepository;
import com.biblioteca.catalogo.circulacion.CirculacionFalsa;
import com.biblioteca.catalogo.circulacion.DatosCirculacion;
import org.junit.jupiter.api.AfterEach;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Lado proveedor de la API interna de importación: upsert idempotente de lotes por ISBN y clave de
 * Open Library, validación, recuento y sincronización de ejemplares con circulación. Los cuerpos son
 * los que envía importacion-service (CatalogoImportacionClientHttpTests).
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ImportacionInternaIntegrationTests {

    static final String CABECERA = "X-Internal-Token";
    static final String TOKEN = "token-interno-de-pruebas";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired LibroRepository libros;
    @Autowired EjemplarRepository ejemplares;
    @Autowired CirculacionFalsa circulacion;

    @AfterEach
    void reiniciar() {
        circulacion.reiniciar();
    }

    static String libro(String isbn, String clave, String titulo, String... materias) {
        StringBuilder lista = new StringBuilder();
        for (String m : materias) lista.append(lista.isEmpty() ? "" : ",").append('"').append(m).append('"');
        return "{\"isbn\":\"" + isbn + "\",\"titulo\":\"" + titulo + "\",\"autor\":\"Autora\",\"editorial\":\"Ed\","
            + "\"categoria\":\"Historia\",\"anioPublicacion\":2001,\"descripcion\":null,\"portadaUrl\":null,"
            + "\"openlibraryKey\":\"" + clave + "\",\"openlibraryWorkKey\":\"/works/OL1W\",\"materias\":[" + lista + "]}";
    }

    private ResultActions lote(String... libros) throws Exception {
        return mvc.perform(post("/internal/importacion/lotes").header(CABECERA, TOKEN)
            .contentType(MediaType.APPLICATION_JSON).content("{\"libros\":[" + String.join(",", libros) + "]}"));
    }

    private int contar(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void elLoteCreaLibrosMateriasYRelacionesYEsIdempotente() throws Exception {
        String a = libro("9990000000001", "/books/OLT1M", "Importado uno", "Historia antigua", "Roma");
        String b = libro("9990000000002", "/books/OLT2M", "Importado dos", "Roma");
        lote(a, b).andExpect(status().isOk())
            .andExpect(jsonPath("$.insertados").value(2)).andExpect(jsonPath("$.existentes").value(0))
            .andExpect(jsonPath("$.materiasNuevas").value(2)).andExpect(jsonPath("$.relacionesNuevas").value(3));
        assertEquals("OPEN_LIBRARY", jdbc.queryForObject(
            "SELECT origen FROM libros WHERE openlibrary_key = '/books/OLT1M'", String.class));

        // Repetir el mismo lote no duplica nada
        lote(a, b).andExpect(status().isOk())
            .andExpect(jsonPath("$.insertados").value(0)).andExpect(jsonPath("$.existentes").value(2))
            .andExpect(jsonPath("$.materiasNuevas").value(0)).andExpect(jsonPath("$.relacionesNuevas").value(0));
        assertEquals(2, contar("SELECT count(*) FROM libros WHERE openlibrary_key IN ('/books/OLT1M', '/books/OLT2M')"));
        assertEquals(1, contar("SELECT count(*) FROM materias WHERE nombre = 'Roma'"));
    }

    @Test
    void unLibroExistentePorIsbnConGuionesNoSeModificaPeroRecibeLasMaterias() throws Exception {
        Libro manual = libros.saveAndFlush(new Libro("978-0-00-000000-9", "Título manual", "Autor manual", null, null, 1999));
        ejemplares.saveAndFlush(new Ejemplar(manual, "EJ-IMPORT-MANUAL"));

        lote(libro("9780000000009", "/books/OLT3M", "Título de Open Library", "Ensayo"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.insertados").value(0)).andExpect(jsonPath("$.existentes").value(1))
            .andExpect(jsonPath("$.relacionesNuevas").value(1));

        assertEquals("Título manual", jdbc.queryForObject("SELECT titulo FROM libros WHERE id = ?", String.class, manual.getId()));
        assertEquals(0, contar("SELECT count(*) FROM libros WHERE openlibrary_key = '/books/OLT3M'"));
        assertEquals(1, contar("SELECT count(*) FROM libro_materias WHERE libro_id = ?", manual.getId()));
        assertEquals(1, contar("SELECT count(*) FROM ejemplares WHERE libro_id = ?", manual.getId()));
    }

    @Test
    void loteNoValidoDevuelve400SinCambios() throws Exception {
        int antes = contar("SELECT count(*) FROM libros");
        for (String cuerpo : new String[]{"{}", "{\"libros\":[{\"isbn\":\"1\"}]}", "{",
                "{\"libros\":[" + libro("9990000000003", "/books/OLT4M", "").replace("\"titulo\":\"\"", "\"titulo\":null") + "]}"}) {
            mvc.perform(post("/internal/importacion/lotes").header(CABECERA, TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("DATOS_NO_VALIDOS"));
        }
        assertEquals(antes, contar("SELECT count(*) FROM libros"));
    }

    @Test
    void recuentoYProteccionConTokenInterno() throws Exception {
        int total = contar("SELECT count(*) FROM libros");
        mvc.perform(get("/internal/importacion/recuento").header(CABECERA, TOKEN))
            .andExpect(status().isOk()).andExpect(jsonPath("$.libros").value(total));
        mvc.perform(get("/internal/importacion/recuento")).andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/importacion/lotes").header(CABECERA, "incorrecto")
                .contentType(MediaType.APPLICATION_JSON).content("{\"libros\":[]}"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void sincronizarDaDeAltaLosEjemplaresYRefrescaLaReplica() throws Exception {
        long prestado = jdbc.queryForObject("SELECT id FROM ejemplares WHERE codigo = 'EJ-0002'", Long.class);
        long libro = jdbc.queryForObject("SELECT libro_id FROM ejemplares WHERE id = ?", Long.class, prestado);
        // Circulación ya conoce esa copia como prestada (versión 1)
        circulacion.actualizarEjemplar(prestado, new DatosCirculacion(libro, true, null, "EJ-0002"));
        circulacion.prestar(prestado);
        int total = contar("SELECT count(*) FROM ejemplares");

        mvc.perform(post("/internal/importacion/sincronizacion").header(CABECERA, TOKEN))
            .andExpect(status().isOk()).andExpect(jsonPath("$.ejemplares").value(total));

        long codigos = jdbc.queryForList("SELECT id FROM ejemplares", Long.class).stream()
            .filter(id -> circulacion.codigo(id) != null).count();
        assertEquals(total, codigos);
        assertEquals("PRESTADO", jdbc.queryForObject("SELECT estado FROM ejemplares WHERE id = ?", String.class, prestado));
        assertEquals(1L, jdbc.queryForObject("SELECT version_circulacion FROM ejemplares WHERE id = ?", Long.class, prestado));
    }

    @Test
    void sincronizarConCirculacionCaidaDevuelve503() throws Exception {
        circulacion.caido(true);
        mvc.perform(post("/internal/importacion/sincronizacion").header(CABECERA, TOKEN))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.codigo").value("SERVICIO_NO_DISPONIBLE"));
    }
}
