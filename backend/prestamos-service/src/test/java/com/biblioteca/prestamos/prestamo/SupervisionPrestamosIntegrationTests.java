package com.biblioteca.prestamos.prestamo;

import com.biblioteca.prestamos.PrestamosApplication;
import com.biblioteca.prestamos.catalogo.CatalogoFalso;
import com.biblioteca.prestamos.pruebas.CirculacionDePrueba;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.UsuariosFalsos;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

/** API real del servicio con SQL H2 aislado y clientes de Usuarios/Catálogo simulados. */
@SpringBootTest(classes = PrestamosApplication.class)
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class SupervisionPrestamosIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CirculacionDePrueba datos;
    @Autowired PrestamoRepository prestamos;
    @Autowired EjemplarCirculacionRepository copias;
    @Autowired UsuariosFalsos usuarios;
    @Autowired CatalogoFalso catalogo;

    EstadoUsuario ana;
    EstadoUsuario luis;
    long libro;
    long activo;
    long segundoActivo;
    long vencido;
    long devuelto;
    LocalDateTime ahora;

    @BeforeEach
    void preparar() {
        jdbc.update("DELETE FROM prestamos");
        usuarios.caido(false);
        catalogo.caido(false);
        ana = usuarios.estudiante();
        luis = usuarios.estudiante();
        libro = catalogo.libro("Libro de supervisión");
        ahora = LocalDateTime.now().withNano(0);
        activo = crear(ana.id(), "SUP-1", ahora.minusDays(40), ahora.plusDays(2), null);
        segundoActivo = crear(ana.id(), "SUP-2", ahora.minusDays(40), ahora.plusDays(3), null);
        vencido = crear(luis.id(), "SUP-3", ahora.minusDays(50), ahora.minusDays(1), null);
        devuelto = crear(ana.id(), "SUP-4", ahora.minusDays(60), ahora.minusDays(30), ahora.minusDays(20));
    }

    @AfterEach
    void restaurarServicios() {
        usuarios.caido(false);
        catalogo.caido(false);
    }

    private long crear(long usuario, String codigo, LocalDateTime inicio, LocalDateTime fin, LocalDateTime devolucion) {
        long copia = datos.copia(libro, codigo);
        long id = prestamos.saveAndFlush(new Prestamo(copias.findById(copia).orElseThrow(), usuario)).getId();
        jdbc.update("UPDATE prestamos SET fecha_prestamo = ?, fecha_vencimiento = ?, fecha_devolucion = ?, estado = ? WHERE id = ?",
            inicio, fin, devolucion, devolucion == null ? "ACTIVO" : "DEVUELTO", id);
        return id;
    }

    @Test
    void personalConsultaConDatosRemotosYPaginacionEstable() throws Exception {
        for (String rol : List.of("LIBRARIAN", "ADMIN")) {
            var personal = usuarios.crear(rol, true);
            mvc.perform(get("/api/prestamos").cookie(usuarios.sesion(personal)).param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(4)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].id").value(activo))
                .andExpect(jsonPath("$.content[1].id").value(segundoActivo))
                .andExpect(jsonPath("$.content[0].usuarioId").value(ana.id()))
                .andExpect(jsonPath("$.content[0].estudianteNombre").value("EstadoUsuario " + ana.id()))
                .andExpect(jsonPath("$.content[0].estudianteEmail").value("usuario" + ana.id() + "@example.com"))
                .andExpect(jsonPath("$.content[0].titulo").value("Libro de supervisión"))
                .andExpect(jsonPath("$.content[0].ejemplarCodigo").value("SUP-1"))
                .andExpect(jsonPath("$.content[0].ejemplarId").isNumber())
                .andExpect(jsonPath("$.content[0].fechaPrestamo").isNotEmpty())
                .andExpect(jsonPath("$.content[0].fechaVencimiento").isNotEmpty())
                .andExpect(jsonPath("$.datosIncompletos").value(false));
        }
    }

    @Test
    void filtrosSeAplicanAntesDePaginarYCalcularTotales() throws Exception {
        for (String estado : List.of("ACTIVO", "VENCIDO", "DEVUELTO")) {
            int total = estado.equals("ACTIVO") ? 2 : 1;
            mvc.perform(get("/api/prestamos").with(user("personal").roles("LIBRARIAN"))
                    .param("estado", estado).param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].estado").value(estado))
                .andExpect(jsonPath("$.totalElements").value(total))
                .andExpect(jsonPath("$.totalPages").value(total));
        }
        assertEquals("ACTIVO", jdbc.queryForObject("SELECT estado FROM prestamos WHERE id = ?", String.class, vencido),
            "La consulta no cambia la persistencia para representar un vencido");
    }

    @Test
    void paginaPosteriorYOrdenAscendenteRespetanLasFechas() throws Exception {
        mvc.perform(get("/api/prestamos").with(user("personal").roles("ADMIN"))
                .param("size", "2").param("page", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(vencido))
            .andExpect(jsonPath("$.content[1].id").value(devuelto));
        mvc.perform(get("/api/prestamos").with(user("personal").roles("ADMIN"))
                .param("sort", "fechaPrestamo,asc"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(devuelto))
            .andExpect(jsonPath("$.content[1].id").value(vencido));
    }

    @Test
    void historialSeOrdenaPorDevolucionYNoPorFechaDeInicio() throws Exception {
        long reciente = crear(luis.id(), "SUP-5", ahora.minusDays(100), ahora.minusDays(70), ahora.minusDays(1));
        mvc.perform(get("/api/prestamos").with(user("personal").roles("LIBRARIAN"))
                .param("estado", "DEVUELTO").param("sort", "fechaDevolucion,desc"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(reciente))
            .andExpect(jsonPath("$.content[0].fechaDevolucion").isNotEmpty())
            .andExpect(jsonPath("$.content[1].id").value(devuelto));
        mvc.perform(get("/api/prestamos").with(user("personal").roles("LIBRARIAN"))
                .param("estado", "DEVUELTO").param("sort", "fechaDevolucion,asc"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(devuelto));
    }

    @Test
    void sinResultadosDaPaginaVaciaSinConsultarUsuarios() throws Exception {
        jdbc.update("DELETE FROM prestamos");
        long llamadas = usuarios.llamadas();
        mvc.perform(get("/api/prestamos").with(user("personal").roles("ADMIN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)))
            .andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.totalPages").value(0))
            .andExpect(jsonPath("$.datosIncompletos").value(false));
        assertEquals(llamadas, usuarios.llamadas());
    }

    @Test
    void paginaFueraDeRangoConservaElTotalReal() throws Exception {
        mvc.perform(get("/api/prestamos").with(user("personal").roles("ADMIN")).param("page", "99"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)))
            .andExpect(jsonPath("$.page").value(99)).andExpect(jsonPath("$.totalElements").value(4))
            .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void estudianteAnonimoYOtrosRolesNoAccedenALosPrestamosGenerales() throws Exception {
        long llamadas = usuarios.llamadas();
        mvc.perform(get("/api/prestamos")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/prestamos").cookie(usuarios.sesion(ana))).andExpect(status().isForbidden());
        mvc.perform(get("/api/prestamos").with(user("otro").roles("OTHER"))).andExpect(status().isForbidden());
        assertEquals(llamadas, usuarios.llamadas());
        mvc.perform(get("/api/prestamos/mios").cookie(usuarios.sesion(ana))).andExpect(status().isOk());
        mvc.perform(get("/api/prestamos/mios").with(user("personal").roles("LIBRARIAN")))
            .andExpect(status().isForbidden());
    }

    @Test
    void rechazaFiltrosYLimitesNoValidosCon400() throws Exception {
        for (String consulta : List.of("estado=OTRO", "estado=TODOS", "page=-1", "page=x", "size=0", "size=101",
                "page=2147483647", "sort=usuarioId,desc", "sort=fechaPrestamo,otro")) {
            mvc.perform(get("/api/prestamos?" + consulta).with(user("personal").roles("ADMIN")))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.codigo").value("FILTROS_NO_VALIDOS"));
        }
    }

    @Test
    void caidaDeUsuariosConservaLosPrestamosYLosTitulos() throws Exception {
        usuarios.caido(true);
        mvc.perform(get("/api/prestamos").with(user("personal").roles("ADMIN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4))
            .andExpect(jsonPath("$.content[0].estudianteNombre").value(nullValue()))
            .andExpect(jsonPath("$.content[0].estudianteEmail").value(nullValue()))
            .andExpect(jsonPath("$.content[0].titulo").value("Libro de supervisión"))
            .andExpect(jsonPath("$.datosIncompletos").value(true));
    }

    @Test
    void caidaDeCatalogoConservaLosPrestamosYLosDatosDelEstudiante() throws Exception {
        catalogo.caido(true);
        mvc.perform(get("/api/prestamos").with(user("personal").roles("ADMIN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4))
            .andExpect(jsonPath("$.content[0].titulo").value(nullValue()))
            .andExpect(jsonPath("$.content[0].estudianteNombre").value("EstadoUsuario " + ana.id()))
            .andExpect(jsonPath("$.datosIncompletos").value(true));
    }

    @Test
    void usuarioEliminadoYLibroRetiradoNoOcultanElHistorial() throws Exception {
        usuarios.borrar(ana.id());
        catalogo.retirar(libro);
        jdbc.update("UPDATE ejemplares_circulacion SET codigo = NULL WHERE codigo = 'SUP-4'");
        mvc.perform(get("/api/prestamos").with(user("personal").roles("ADMIN")).param("estado", "DEVUELTO"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(devuelto))
            .andExpect(jsonPath("$.content[0].estudianteNombre").value(nullValue()))
            .andExpect(jsonPath("$.content[0].titulo").value("Libro de supervisión"))
            .andExpect(jsonPath("$.content[0].ejemplarCodigo", startsWith("#")))
            .andExpect(jsonPath("$.datosIncompletos").value(true));
    }

    @Test
    void openApiDescribeFiltrosRespuestaYPermisosDeAcceso() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['/api/prestamos'].get.summary").value("Supervisar préstamos por estado"))
            .andExpect(jsonPath("$.paths['/api/prestamos'].get.description", containsString("LIBRARIAN y ADMIN")))
            .andExpect(jsonPath("$.paths['/api/prestamos'].get.parameters[?(@.name == 'estado')]").isNotEmpty())
            .andExpect(jsonPath("$.paths['/api/prestamos'].get.parameters[?(@.name == 'page')]").isNotEmpty())
            .andExpect(jsonPath("$.paths['/api/prestamos'].get.parameters[?(@.name == 'size')]").isNotEmpty())
            .andExpect(jsonPath("$.paths['/api/prestamos'].get.parameters[?(@.name == 'sort')]").isNotEmpty())
            .andExpect(jsonPath("$.paths['/api/prestamos'].get.responses['200']").exists())
            .andExpect(jsonPath("$.paths['/api/prestamos'].get.responses['400']").exists())
            .andExpect(jsonPath("$.paths['/api/prestamos'].get.responses['401']").exists())
            .andExpect(jsonPath("$.paths['/api/prestamos'].get.responses['403']").exists())
            .andExpect(jsonPath("$.components.schemas.PrestamoSupervisadoResponse.properties.estudianteNombre").exists())
            .andExpect(jsonPath("$.components.schemas.PaginaSupervisionResponse.properties.totalPages").exists());
    }

    @Test
    void canceladosNoSeConfundenConPrestamosActivosNiDevoluciones() throws Exception {
        long cancelado = crear(ana.id(), "SUP-CANCELADO", ahora.minusDays(80), ahora.minusDays(50), null);
        jdbc.update("UPDATE prestamos SET estado = 'CANCELADO' WHERE id = ?", cancelado);
        mvc.perform(get("/api/prestamos").with(user("personal").roles("ADMIN")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4))
            .andExpect(jsonPath("$.content[?(@.id == " + cancelado + ")]").isEmpty());
    }
}
