package com.biblioteca.importacion;

import com.biblioteca.importacion.catalogo.CatalogoFalso;
import com.biblioteca.importacion.csv.LectorCatalogo;
import com.biblioteca.importacion.csv.ZipDePrueba;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Importaciones de punta a punta con H2 y Catálogo simulado (la importación corre en el hilo de la prueba):
 * lotes de 1.000, idempotencia, errores de validación, Catálogo caído, una sola importación a la vez y
 * permisos de /api/importaciones.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ImportacionIntegrationTests {

    @Autowired MockMvc mvc;
    @Autowired ImportacionService servicio;
    @Autowired CatalogoFalso catalogo;
    @Autowired JdbcTemplate jdbc;
    @TempDir Path carpeta;

    @BeforeEach
    void preparar() {
        jdbc.update("DELETE FROM importaciones");
        catalogo.reiniciar();
    }

    @AfterEach
    void restaurar() {
        usarArchivo("target/no-existe.zip");
    }

    private void usarArchivo(String ruta) {
        ReflectionTestUtils.setField(servicio, "archivo", ruta);
    }

    private void usarZip(ZipDePrueba zip) throws Exception {
        usarArchivo(zip.escribir(carpeta).toString());
    }

    private ResultActions lanzar(String rol) throws Exception {
        return mvc.perform(post("/api/importaciones").with(user("personal").roles(rol)).with(csrf()));
    }

    @Test
    void importaEnLotesDeMilYSincronizaCirculacion() throws Exception {
        usarZip(ZipDePrueba.conLibros(2500));

        lanzar("LIBRARIAN").andExpect(status().isAccepted())
            .andExpect(header().string("Location", containsString("/api/importaciones/")))
            .andExpect(jsonPath("$.estado").value("COMPLETADA"))
            .andExpect(jsonPath("$.modo").value("MANUAL"))
            .andExpect(jsonPath("$.filasTotales").value(2500))
            .andExpect(jsonPath("$.filasProcesadas").value(2500))
            .andExpect(jsonPath("$.librosInsertados").value(2500))
            .andExpect(jsonPath("$.librosExistentes").value(0))
            .andExpect(jsonPath("$.ejemplaresSincronizados").value(4))
            .andExpect(jsonPath("$.errores.length()").value(0))
            .andExpect(jsonPath("$.iniciadaEn").isNotEmpty())
            .andExpect(jsonPath("$.finalizadaEn").isNotEmpty());

        assertEquals(java.util.List.of(1000, 1000, 500), catalogo.lotes());
        assertEquals(1, catalogo.sincronizaciones());
        assertEquals(java.util.List.of("Historia", "Arte, moderno"), catalogo.libros().get("/books/OL7M").materias());
    }

    @Test
    void repetirLaImportacionNoDuplicaLibros() throws Exception {
        usarZip(ZipDePrueba.conLibros(2500));
        lanzar("ADMIN").andExpect(jsonPath("$.estado").value("COMPLETADA"));

        lanzar("ADMIN").andExpect(status().isAccepted())
            .andExpect(jsonPath("$.estado").value("COMPLETADA"))
            .andExpect(jsonPath("$.librosInsertados").value(0))
            .andExpect(jsonPath("$.librosExistentes").value(2500));
        assertEquals(2500, catalogo.libros().size());
    }

    @Test
    void conErroresDeValidacionFallaSinEnviarNada() throws Exception {
        usarZip(ZipDePrueba.conLibros(2500).anadir(LectorCatalogo.LIBROS,
            "9000000000001,Repetido,Autor,,,,,,/books/OLR1M,,OPEN_LIBRARY\n"));

        String id = lanzar("LIBRARIAN").andExpect(status().isAccepted())
            .andExpect(jsonPath("$.estado").value("FALLIDA"))
            .andExpect(jsonPath("$.errores[0]").value(containsString("ISBN repetido 9000000000001")))
            .andReturn().getResponse().getHeader("Location");

        assertTrue(catalogo.lotes().isEmpty());
        assertEquals(0, catalogo.sincronizaciones());
        mvc.perform(get(id).with(user("personal").roles("LIBRARIAN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("FALLIDA"));
    }

    @Test
    void siCatalogoCaeLaImportacionQuedaFallidaYSePuedeRepetir() throws Exception {
        usarZip(ZipDePrueba.conLibros(2500));
        catalogo.caerTrasLotes(2);

        lanzar("LIBRARIAN").andExpect(jsonPath("$.estado").value("FALLIDA"))
            .andExpect(jsonPath("$.filasProcesadas").value(2000))
            .andExpect(jsonPath("$.errores[0]").value(containsString("catálogo no está disponible")))
            .andExpect(jsonPath("$.errores[0]").value(containsString("no los duplica")));
        assertEquals(0, catalogo.sincronizaciones());

        catalogo.caerTrasLotes(-1);
        catalogo.caido(false);
        lanzar("LIBRARIAN").andExpect(jsonPath("$.estado").value("COMPLETADA"))
            .andExpect(jsonPath("$.librosInsertados").value(500))
            .andExpect(jsonPath("$.librosExistentes").value(2000));
    }

    @Test
    void archivoQueNoExisteEsFallida() throws Exception {
        lanzar("LIBRARIAN").andExpect(jsonPath("$.estado").value("FALLIDA"))
            .andExpect(jsonPath("$.errores[0]").value(containsString("No se encuentra el archivo")));
    }

    @Test
    void soloUnaImportacionALaVezYLasInterrumpidasSeMarcanFallidas() throws Exception {
        jdbc.update("INSERT INTO importaciones (estado, modo, archivo, creada_en) VALUES ('EN_CURSO', 'AUTOMATICA', 'x.zip', CURRENT_TIMESTAMP)");

        lanzar("LIBRARIAN").andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("IMPORTACION_EN_CURSO"));

        servicio.marcarInterrumpidas();
        mvc.perform(get("/api/importaciones").with(user("personal").roles("ADMIN")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].estado").value("FALLIDA"))
            .andExpect(jsonPath("$[0].errores[0]").value(containsString("Interrumpida")));
        usarZip(ZipDePrueba.conLibros(2500));
        lanzar("LIBRARIAN").andExpect(status().isAccepted());
    }

    @Test
    void consultasYErrores() throws Exception {
        mvc.perform(get("/api/importaciones/999999").with(user("personal").roles("LIBRARIAN")))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.codigo").value("IMPORTACION_NO_ENCONTRADA"));
        mvc.perform(get("/api/importaciones/abc").with(user("personal").roles("LIBRARIAN")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("DATOS_NO_VALIDOS"));
        mvc.perform(get("/api/importaciones").with(user("personal").roles("LIBRARIAN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void permisos() throws Exception {
        mvc.perform(post("/api/importaciones").with(csrf())).andExpect(status().isUnauthorized());
        lanzar("STUDENT").andExpect(status().isForbidden());
        mvc.perform(get("/api/importaciones").with(user("lector").roles("STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/importaciones").with(user("personal").roles("LIBRARIAN")))
            .andExpect(status().isForbidden());
        mvc.perform(get("/internal/importacion/recuento").header("X-Internal-Token", "token-interno-de-pruebas"))
            .andExpect(status().is4xxClientError());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM importaciones", Integer.class));
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['/api/importaciones'].post.responses['202']").exists());
    }
}
