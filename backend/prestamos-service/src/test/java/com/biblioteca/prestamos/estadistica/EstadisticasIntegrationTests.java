package com.biblioteca.prestamos.estadistica;

import com.biblioteca.prestamos.catalogo.CatalogoFalso;
import com.biblioteca.prestamos.prestamo.*;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import jakarta.servlet.http.Cookie;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Mantiene vivo el contexto creador de H2 aunque otras suites usen @DirtiesContext.
@SpringBootTest(properties = "pruebas.contexto=estadisticas")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class EstadisticasIntegrationTests {
    static final String BASE = "/api/prestamos/estadisticas";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PrestamoRepository prestamos;
    @Autowired EjemplarCirculacionRepository copias;
    @Autowired CirculacionDePrueba datos;
    @Autowired CatalogoFalso catalogo;
    @Autowired UsuariosFalsos usuarios;
    long libroA, libroB, libroC, activo;
    LocalDateTime ahora;

    @BeforeEach void preparar() {
        jdbc.update("DELETE FROM prestamos"); catalogo.caido(false); usuarios.caido(false);
        ahora = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        libroA = catalogo.libro("Libro A"); libroB = catalogo.libro("Libro B"); libroC = catalogo.libro("Libro C");
        long a = copia(libroA);
        crear(a, "DEVUELTO", ahora.minusDays(30));
        activo = crear(a, "ACTIVO", ahora.plusDays(2));
        crear(copia(libroA), "ACTIVO", ahora.minusDays(1));
        long b = copia(libroB), renovado = crear(b, "DEVUELTO", ahora.minusDays(30));
        jdbc.update("UPDATE prestamos SET numero_renovaciones = 2 WHERE id = ?", renovado);
        crear(b, "DEVUELTO", ahora.minusDays(30));
        long c = copia(libroC);
        crear(c, "DEVUELTO", ahora.minusDays(30)); crear(c, "ACTIVO", ahora.plusDays(3));
        long cancelado = copia(catalogo.libro("Solo cancelados"));
        for (int i = 0; i < 5; i++) crear(cancelado, "CANCELADO", ahora.minusDays(1));
        catalogo.libro("Nunca prestado");
    }
    @AfterEach void restaurar() { catalogo.caido(false); usuarios.caido(false); }
    private long copia(long libro) { return datos.copia(libro, "EST-" + UUID.randomUUID()); }
    private long crear(long copia, String estado, LocalDateTime vencimiento) {
        long id = prestamos.saveAndFlush(new Prestamo(copias.findById(copia).orElseThrow(), 100L)).getId();
        jdbc.update("UPDATE prestamos SET estado = ?, fecha_prestamo = ?, fecha_vencimiento = ?, fecha_devolucion = ? WHERE id = ?",
            estado, ahora.minusDays(60), vencimiento, estado.equals("DEVUELTO") ? ahora.minusDays(1) : null, id);
        return id;
    }

    @ParameterizedTest @ValueSource(strings = {"LIBRARIAN", "ADMIN"})
    void personalConsultaLosRecuentosYElRankingRealPorLibro(String rol) throws Exception {
        Cookie sesion = usuarios.sesion(usuarios.crear(rol, true));
        mvc.perform(get(BASE + "/resumen").cookie(sesion)).andExpect(status().isOk())
            .andExpect(jsonPath("$.activos").value(2)).andExpect(jsonPath("$.vencidos").value(1));
        mvc.perform(get(BASE + "/libros-mas-prestados").cookie(sesion)).andExpect(status().isOk())
            .andExpect(jsonPath("$.libros", hasSize(3))).andExpect(jsonPath("$.datosIncompletos").value(false))
            .andExpect(jsonPath("$.libros[*].libroId", contains((int) libroA, (int) libroB, (int) libroC)))
            .andExpect(jsonPath("$.libros[*].totalPrestamos", contains(3, 2, 2)))
            .andExpect(jsonPath("$.libros[*].titulo", contains("Libro A", "Libro B", "Libro C")));
    }

    @Test void sinRegistrosDevuelveCerosYListaVaciaAunqueCatalogoNoResponda() throws Exception {
        jdbc.update("DELETE FROM prestamos"); catalogo.caido(true); usuarios.caido(true);
        mvc.perform(get(BASE + "/resumen").with(user("personal").roles("ADMIN"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.activos").value(0)).andExpect(jsonPath("$.vencidos").value(0));
        mvc.perform(get(BASE + "/libros-mas-prestados").with(user("personal").roles("ADMIN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.libros", hasSize(0)))
            .andExpect(jsonPath("$.datosIncompletos").value(false));
    }

    @Test void elInstanteExactoDeVencimientoSeCuentaUnaVezYLaConsultaNoModificaElEstado() {
        jdbc.update("UPDATE prestamos SET fecha_vencimiento = ? WHERE id = ?", ahora, activo);
        assertEquals(new ResumenEstadisticasResponse(1, 2), prestamos.resumenEstadisticas(ahora));
        assertEquals("ACTIVO", jdbc.queryForObject("SELECT estado FROM prestamos WHERE id = ?", String.class, activo));
    }

    @Test void limitaADiezEnLaBaseYDesempataPorId() throws Exception {
        List<Integer> ids = new ArrayList<>(List.of((int) libroA, (int) libroB, (int) libroC));
        for (int i = 0; i < 12; i++) {
            long libro = catalogo.libro("Libro extra " + i);
            crear(copia(libro), "DEVUELTO", ahora.minusDays(30));
            if (i < 7) ids.add((int) libro);
        }
        mvc.perform(get(BASE + "/libros-mas-prestados").with(user("personal").roles("LIBRARIAN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.libros", hasSize(10)))
            .andExpect(jsonPath("$.libros[*].libroId", contains(ids.toArray())));
    }

    @Test void unaCaidaDeCatalogoConservaLosRecuentosYElRankingSinInventarTitulos() throws Exception {
        catalogo.caido(true);
        mvc.perform(get(BASE + "/resumen").with(user("personal").roles("ADMIN"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.activos").value(2)).andExpect(jsonPath("$.vencidos").value(1));
        mvc.perform(get(BASE + "/libros-mas-prestados").with(user("personal").roles("ADMIN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.libros", hasSize(3)))
            .andExpect(jsonPath("$.libros[0].libroId").value(libroA))
            .andExpect(jsonPath("$.libros[0].totalPrestamos").value(3))
            .andExpect(jsonPath("$.libros[0].titulo").value(nullValue()))
            .andExpect(jsonPath("$.datosIncompletos").value(true));
    }

    @Test void unLibroDesconocidoEnCatalogoConservaSuEstadisticaYMarcaDatosIncompletos() throws Exception {
        crear(copia(999_999_999L), "DEVUELTO", ahora.minusDays(30));
        mvc.perform(get(BASE + "/libros-mas-prestados").with(user("personal").roles("ADMIN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.libros", hasSize(4)))
            .andExpect(jsonPath("$.libros[3].libroId").value(999_999_999))
            .andExpect(jsonPath("$.libros[3].titulo").value(nullValue()))
            .andExpect(jsonPath("$.libros[3].totalPrestamos").value(1))
            .andExpect(jsonPath("$.datosIncompletos").value(true));
    }

    @Test void anonimoTokenInvalidoYRolesAjenosNoAcceden() throws Exception {
        for (String ruta : List.of("/resumen", "/libros-mas-prestados")) {
            mvc.perform(get(BASE + ruta)).andExpect(status().isUnauthorized());
            mvc.perform(get(BASE + ruta).cookie(new Cookie("BIBLIOTECA_TOKEN", "invalido")))
                .andExpect(status().isUnauthorized());
            mvc.perform(get(BASE + ruta).cookie(usuarios.sesion(usuarios.estudiante())))
                .andExpect(status().isForbidden()).andExpect(content().contentTypeCompatibleWith("application/problem+json"));
            for (String rol : List.of("OTHER", "INTERNAL"))
                mvc.perform(get(BASE + ruta).with(user("otro").roles(rol))).andExpect(status().isForbidden());
        }
    }

    @Test void openApiDocumentaOperacionesRespuestasYCampos() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['" + BASE + "/resumen'].get.responses['200']").exists())
            .andExpect(jsonPath("$.paths['" + BASE + "/libros-mas-prestados'].get.responses['200']").exists())
            .andExpect(jsonPath("$.paths['" + BASE + "/resumen'].get.responses['401']").exists())
            .andExpect(jsonPath("$.paths['" + BASE + "/libros-mas-prestados'].get.responses['403']").exists())
            .andExpect(jsonPath("$.components.schemas.ResumenEstadisticasResponse.properties.activos.format").value("int64"))
            .andExpect(jsonPath("$.components.schemas.LibrosMasPrestadosResponse.properties.datosIncompletos").exists());
    }
}
