package com.biblioteca.prestamos.prestamo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CirculacionInternaIntegrationTests {
    @Autowired WebApplicationContext contexto;
    @Autowired JdbcTemplate jdbc;
    MockMvc mvc;

    @BeforeEach void preparar() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
    }

    @Test void altaEsIdempotenteYProtegidaPorToken() throws Exception {
        String ruta = "/internal/ejemplares/987654";
        String cuerpo = "{\"libroId\":123,\"activo\":true}";
        mvc.perform(put(ruta).contentType(MediaType.APPLICATION_JSON).content(cuerpo))
            .andExpect(status().isUnauthorized());
        for (int i = 0; i < 2; i++) {
            mvc.perform(put(ruta).header("X-Internal-Token", "token-interno-de-pruebas")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isOk());
        }
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM ejemplares_circulacion WHERE ejemplar_id = 987654", Integer.class));
        mvc.perform(put(ruta).header("X-Internal-Token", "token-interno-de-pruebas")
            .contentType(MediaType.APPLICATION_JSON).content("{\"libroId\":456,\"activo\":true}"))
            .andExpect(status().isConflict());
    }

    /** Contrato del proveedor para catalogo-service (CirculacionClient): cuerpo con código y respuesta. */
    @Test void altaConCodigoGuardaElCodigoYDevuelveElEstado() throws Exception {
        String ruta = "/internal/ejemplares/987655";
        mvc.perform(put(ruta).header("X-Internal-Token", "token-interno-de-pruebas")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"libroId\":123,\"activo\":true,\"estado\":null,\"codigo\":\"EJ-CONTRATO\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ejemplarId").value(987655))
            .andExpect(jsonPath("$.libroId").value(123))
            .andExpect(jsonPath("$.activo").value(true))
            .andExpect(jsonPath("$.estado").value("DISPONIBLE"))
            .andExpect(jsonPath("$.version").isNumber());
        assertEquals("EJ-CONTRATO", jdbc.queryForObject(
            "SELECT codigo FROM ejemplares_circulacion WHERE ejemplar_id = 987655", String.class));
        // Sin código (cambio de estado) se conserva el anterior
        mvc.perform(put(ruta).header("X-Internal-Token", "token-interno-de-pruebas")
                .contentType(MediaType.APPLICATION_JSON).content("{\"libroId\":123,\"activo\":true,\"estado\":\"PRESTADO\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PRESTADO"));
        assertEquals("EJ-CONTRATO", jdbc.queryForObject(
            "SELECT codigo FROM ejemplares_circulacion WHERE ejemplar_id = 987655", String.class));
        mvc.perform(put(ruta).header("X-Internal-Token", "token-interno-de-pruebas")
                .contentType(MediaType.APPLICATION_JSON).content("{\"libroId\":123,\"activo\":true,\"codigo\":\"" + "X".repeat(51) + "\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("DATOS_NO_VALIDOS"));
    }

    @Test void retiradaConPrestamoActivoDevuelveConflicto() throws Exception {
        Long id = jdbc.queryForObject("SELECT MIN(ejemplar_id) FROM ejemplares_circulacion", Long.class);
        Long libro = jdbc.queryForObject("SELECT libro_id FROM ejemplares_circulacion WHERE ejemplar_id = ?", Long.class, id);
        jdbc.update("INSERT INTO prestamos (ejemplar_id, usuario_id, fecha_prestamo, fecha_vencimiento, estado) "
            + "VALUES (?, 99, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '30' DAY, 'ACTIVO')", id);
        mvc.perform(put("/internal/ejemplares/{id}", id)
            .header("X-Internal-Token", "token-interno-de-pruebas").contentType(MediaType.APPLICATION_JSON)
            .content("{\"libroId\":" + libro + ",\"activo\":false}"))
            .andExpect(status().isConflict());
        assertEquals(Boolean.TRUE, jdbc.queryForObject(
            "SELECT activo FROM ejemplares_circulacion WHERE ejemplar_id = ?", Boolean.class, id));
    }
}
