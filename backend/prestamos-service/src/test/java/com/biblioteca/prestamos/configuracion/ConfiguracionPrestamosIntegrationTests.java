package com.biblioteca.prestamos.configuracion;

import com.biblioteca.prestamos.PrestamosApplication;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import jakarta.persistence.EntityManager;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * API de configuración de préstamos (US18, #154) con Flyway sobre H2: la fila inicial la crea la
 * migración V3. Cada prueba se deshace al terminar (@Transactional), así que la configuración vuelve a 30/5/2.
 *
 * <p>Contexto propio (propiedad pruebas.contexto): si esta clase es la primera en crear la base H2, su
 * conexión debe seguir abierta hasta el final. PrestamoIntegrationTests cierra el contexto compartido con
 * {@code @DirtiesContext}, y H2 deja inservibles los {@code CHECK ... IN (...)} cuando se cierra la
 * conexión que creó las tablas.
 */
@SpringBootTest(classes = PrestamosApplication.class, properties = "pruebas.contexto=configuracion-prestamos")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ConfiguracionPrestamosIntegrationTests {

    private static final String RUTA = "/api/admin/configuracion-prestamos";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsuariosFalsos usuarios;
    @Autowired EntityManager entityManager;

    EstadoUsuario admin;

    @BeforeEach
    void preparar() {
        usuarios.caido(false);
        admin = usuarios.crear("ADMIN", true);
    }

    private static String json(Object dias, Object maxPrestamos, Object maxRenovaciones) {
        return "{\"diasPrestamo\":" + dias + ",\"maxPrestamosActivos\":" + maxPrestamos
            + ",\"maxRenovaciones\":" + maxRenovaciones + "}";
    }

    private Map<String, Object> filaGuardada() {
        return jdbc.queryForMap("SELECT dias_prestamo, max_prestamos_activos, max_renovaciones, "
            + "actualizado_por_id, actualizado_por_nombre FROM configuracion_prestamos WHERE id = 1");
    }

    @Test
    void flywayCreaLaConfiguracionInicialSinAutor() throws Exception {
        mvc.perform(get(RUTA).cookie(usuarios.sesion(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.diasPrestamo").value(30))
            .andExpect(jsonPath("$.maxPrestamosActivos").value(5))
            .andExpect(jsonPath("$.maxRenovaciones").value(2))
            .andExpect(jsonPath("$.actualizadoPorId").doesNotExist())
            .andExpect(jsonPath("$.actualizadoEn").isNotEmpty());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM configuracion_prestamos", Integer.class));
    }

    @Test
    void adminModificaYQuedaRegistradoQuienYCuando() throws Exception {
        mvc.perform(put(RUTA).cookie(usuarios.sesion(admin)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(21, 3, 0)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.diasPrestamo").value(21))
            .andExpect(jsonPath("$.maxPrestamosActivos").value(3))
            .andExpect(jsonPath("$.maxRenovaciones").value(0))
            .andExpect(jsonPath("$.actualizadoPorId").value(admin.id()))
            .andExpect(jsonPath("$.actualizadoPorNombre").value("EstadoUsuario " + admin.id()))
            .andExpect(jsonPath("$.actualizadoEn").isNotEmpty());

        // Queda guardado: la siguiente consulta y la propia tabla ya tienen los valores nuevos.
        // flush(): Hibernate envía el cambio a la base de datos antes de leerla directamente con SQL.
        entityManager.flush();
        mvc.perform(get(RUTA).cookie(usuarios.sesion(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.diasPrestamo").value(21))
            .andExpect(jsonPath("$.actualizadoPorId").value(admin.id()));
        Map<String, Object> fila = filaGuardada();
        assertEquals(21, ((Number) fila.get("dias_prestamo")).intValue());
        assertEquals(3, ((Number) fila.get("max_prestamos_activos")).intValue());
        assertEquals(0, ((Number) fila.get("max_renovaciones")).intValue());
        assertEquals(admin.id(), ((Number) fila.get("actualizado_por_id")).longValue());
    }

    @Test
    void valoresIncoherentesSeRechazanSinCambiarNada() throws Exception {
        // cuerpo -> campo que debe señalar el error
        Map<String, String> casos = Map.of(
            json(0, 5, 2), "diasPrestamo",
            json(-7, 5, 2), "diasPrestamo",
            json(366, 5, 2), "diasPrestamo",
            json(30, 0, 2), "maxPrestamosActivos",
            json(30, -1, 2), "maxPrestamosActivos",
            json(30, 21, 2), "maxPrestamosActivos",
            json(30, 5, -1), "maxRenovaciones",
            json(30, 5, 11), "maxRenovaciones",
            json("null", 5, 2), "diasPrestamo",
            "{\"diasPrestamo\":30,\"maxPrestamosActivos\":5}", "maxRenovaciones");
        for (var caso : casos.entrySet()) {
            mvc.perform(put(RUTA).cookie(usuarios.sesion(admin)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(caso.getKey()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(ConfiguracionPrestamosExceptionHandler.CODIGO))
                .andExpect(jsonPath("$.errors." + caso.getValue()).isNotEmpty());
        }
        assertEquals(30, ((Number) filaGuardada().get("dias_prestamo")).intValue());
        assertNull(filaGuardada().get("actualizado_por_id"));
    }

    @Test
    void cuerpoMalFormadoOConTextoEsUn400() throws Exception {
        for (String cuerpo : new String[]{"", "{", json("\"treinta\"", 5, 2)}) {
            mvc.perform(put(RUTA).cookie(usuarios.sesion(admin)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(ConfiguracionPrestamosExceptionHandler.CODIGO));
        }
    }

    @Test
    void soloElAdministradorPuedeConsultarYModificar() throws Exception {
        mvc.perform(get(RUTA)).andExpect(status().isUnauthorized());
        mvc.perform(put(RUTA).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json(21, 3, 1)))
            .andExpect(status().isUnauthorized());
        for (String rol : new String[]{"STUDENT", "LIBRARIAN"}) {
            mvc.perform(get(RUTA).with(user("usuario").roles(rol))).andExpect(status().isForbidden());
            mvc.perform(put(RUTA).with(user("usuario").roles(rol)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(json(21, 3, 1)))
                .andExpect(status().isForbidden());
        }
        assertEquals(30, ((Number) filaGuardada().get("dias_prestamo")).intValue());
    }

    @Test
    void modificarSinTokenCsrfSeRechaza() throws Exception {
        mvc.perform(put(RUTA).cookie(usuarios.sesion(admin))
                .contentType(MediaType.APPLICATION_JSON).content(json(21, 3, 1)))
            .andExpect(status().isForbidden());
        mvc.perform(put(RUTA).cookie(usuarios.sesion(admin)).with(csrf().useInvalidToken())
                .contentType(MediaType.APPLICATION_JSON).content(json(21, 3, 1)))
            .andExpect(status().isForbidden());
        assertEquals(30, ((Number) filaGuardada().get("dias_prestamo")).intValue());
    }
}
