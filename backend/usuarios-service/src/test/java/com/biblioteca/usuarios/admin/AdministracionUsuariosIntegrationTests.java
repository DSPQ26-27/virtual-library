package com.biblioteca.usuarios.admin;

import com.biblioteca.comun.seguridad.JwtService;
import com.biblioteca.comun.seguridad.UsuarioToken;
import com.biblioteca.usuarios.UsuariosApplication;
import com.biblioteca.usuarios.usuario.*;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = UsuariosApplication.class)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AdministracionUsuariosIntegrationTests {
    static final String BASE = "/api/usuarios/admin", CLAVE = "ClavePrueba123!";
    @Autowired MockMvc mvc;
    @Autowired UsuarioRepository usuarios;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;
    Usuario admin, alumno, bibliotecario;
    String hash;

    @BeforeEach void preparar() {
        jdbc.update("DELETE FROM usuarios"); hash = passwords.encode(CLAVE);
        admin = crear("Ana Admin", "admin@example.com", "ADMINISTRADOR");
        alumno = crear("Beto Estudiante", "alumno@example.com", "ESTUDIANTE");
        bibliotecario = crear("Celia Bibliotecaria", "biblioteca@example.com", "BIBLIOTECARIO");
    }
    private Usuario crear(String nombre, String email, String rol) {
        Usuario u = new Usuario(); u.setNombre(nombre); u.setEmail(email); u.setRol(rol); u.setPasswordHash(hash);
        return usuarios.saveAndFlush(u);
    }
    private Cookie token(Usuario u) {
        return new Cookie("BIBLIOTECA_TOKEN", jwt.emitir(new UsuarioToken(u.getId(), u.getEmail(), u.getNombre(), Roles.canonico(u.getRol()).orElseThrow())));
    }
    /** Cookies JWT y CSRF reales; no sustituye los filtros de seguridad. */
    private MockHttpServletRequestBuilder escritura(MockHttpServletRequestBuilder request, Cookie cuenta, String cuerpo) throws Exception {
        var csrf = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn().getResponse();
        request.cookie(csrf.getCookie("XSRF-TOKEN"))
            .header("X-CSRF-TOKEN", json.readTree(csrf.getContentAsString()).get("token").asString());
        if (cuenta != null) request.cookie(cuenta);
        return request.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    @Test void listadoPaginadoBuscaNombreOCorreoYNoExponeCredenciales() throws Exception {
        mvc.perform(get(BASE).cookie(token(admin)).param("size", "2"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(2)))
            .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.totalPages").value(2))
            .andExpect(jsonPath("$.content[0].id").value(admin.getId()))
            .andExpect(jsonPath("$.content[0].rol").value("ADMIN"))
            .andExpect(jsonPath("$.content[0].passwordHash").doesNotExist())
            .andExpect(jsonPath("$.content[0].password_hash").doesNotExist());
        mvc.perform(get(BASE).cookie(token(admin)).param("page", "1").param("size", "2"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(bibliotecario.getId()));
        for (String q : List.of(" BETO ", "ALUMNO@EXAMPLE.COM"))
            mvc.perform(get(BASE).cookie(token(admin)).param("q", q)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1))).andExpect(jsonPath("$.content[0].id").value(alumno.getId()));
        mvc.perform(get(BASE).cookie(token(admin)).param("q", "inexistente"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)))
            .andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.totalPages").value(0));
        crear("Literal %_", "literal@example.com", "STUDENT");
        mvc.perform(get(BASE).cookie(token(admin)).param("q", "%_"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)));
    }

    @Test void desactivarBloqueaElLoginYReactivarLoPermiteSinCambiarLaIdentidad() throws Exception {
        String ruta = BASE + "/" + alumno.getId() + "/activo";
        mvc.perform(escritura(patch(ruta), token(admin), "{\"activo\":false}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(false));
        var login = post("/api/auth/login");
        String credenciales = "{\"email\":\"alumno@example.com\",\"password\":\"" + CLAVE + "\"}";
        mvc.perform(escritura(login, null, credenciales)).andExpect(status().isUnauthorized());
        mvc.perform(escritura(patch(ruta), token(admin), "{\"activo\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(alumno.getId()))
            .andExpect(jsonPath("$.activo").value(true));
        mvc.perform(escritura(post("/api/auth/login"), null, credenciales)).andExpect(status().isOk());
        assertEquals(hash, usuarios.findById(alumno.getId()).orElseThrow().getPasswordHash());
    }

    @ParameterizedTest @ValueSource(strings = {"STUDENT", "LIBRARIAN", "ADMIN"})
    void asignarRolSeReflejaEnLaCuentaYEnElSiguienteLogin(String rol) throws Exception {
        mvc.perform(escritura(patch(BASE + "/" + alumno.getId() + "/rol"), token(admin), "{\"rol\":\"" + rol + "\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rol").value(rol));
        mvc.perform(escritura(post("/api/auth/login"), null,
                "{\"email\":\"alumno@example.com\",\"password\":\"" + CLAVE + "\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.roles[0]").value(rol));
    }

    @Test void noPermiteDesactivarseNiQuitarseElRol() throws Exception {
        mvc.perform(escritura(patch(BASE + "/" + admin.getId() + "/activo"), token(admin), "{\"activo\":false}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("AUTOMODIFICACION_NO_PERMITIDA"));
        for (String rol : List.of("STUDENT", "LIBRARIAN"))
            mvc.perform(escritura(patch(BASE + "/" + admin.getId() + "/rol"), token(admin), "{\"rol\":\"" + rol + "\"}"))
                .andExpect(status().isConflict());
        Usuario actual = usuarios.findById(admin.getId()).orElseThrow();
        assertTrue(actual.isActivo()); assertEquals("ADMINISTRADOR", actual.getRol());
        mvc.perform(escritura(patch(BASE + "/" + admin.getId() + "/rol"), token(admin), "{\"rol\":\"ADMIN\"}"))
            .andExpect(status().isOk());
    }

    @Test void anonimosYRolesNoAdministradoresNoAccedenANingunEndpoint() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        for (Usuario cuenta : List.of(alumno, bibliotecario)) {
            mvc.perform(get(BASE).cookie(token(cuenta))).andExpect(status().isForbidden());
            mvc.perform(escritura(patch(BASE + "/" + alumno.getId() + "/activo"), token(cuenta), "{\"activo\":false}"))
                .andExpect(status().isForbidden());
            mvc.perform(escritura(patch(BASE + "/" + alumno.getId() + "/rol"), token(cuenta), "{\"rol\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());
        }
        mvc.perform(escritura(patch(BASE + "/" + alumno.getId() + "/activo"), null, "{\"activo\":false}"))
            .andExpect(status().isUnauthorized());
        assertTrue(usuarios.findById(alumno.getId()).orElseThrow().isActivo());
    }

    @Test void escriturasExigenCsrfValidoAunqueElJwtSeaDeAdministrador() throws Exception {
        String ruta = BASE + "/" + alumno.getId() + "/activo";
        mvc.perform(patch(ruta).cookie(token(admin)).contentType(MediaType.APPLICATION_JSON).content("{\"activo\":false}"))
            .andExpect(status().isForbidden());
        mvc.perform(patch(ruta).cookie(token(admin), new Cookie("XSRF-TOKEN", "cookie"))
                .header("X-CSRF-TOKEN", "incorrecto").contentType(MediaType.APPLICATION_JSON).content("{\"activo\":false}"))
            .andExpect(status().isForbidden());
    }

    @Test void unJwtAnteriorNoPermiteAdministrarTrasDesactivacionOCambioDeRol() throws Exception {
        Cookie anterior = token(admin);
        jdbc.update("UPDATE usuarios SET activo = FALSE WHERE id = ?", admin.getId());
        mvc.perform(get(BASE).cookie(anterior)).andExpect(status().isForbidden());
        jdbc.update("UPDATE usuarios SET activo = TRUE, rol = 'STUDENT' WHERE id = ?", admin.getId());
        mvc.perform(escritura(patch(BASE + "/" + alumno.getId() + "/rol"), anterior, "{\"rol\":\"ADMIN\"}"))
            .andExpect(status().isForbidden());
        assertEquals("ESTUDIANTE", usuarios.findById(alumno.getId()).orElseThrow().getRol());
    }

    @Test void rechazaPeticionesInvalidasYUsuariosInexistentes() throws Exception {
        for (String consulta : List.of("page=-1", "size=0", "size=101", "page=x", "page=2147483647"))
            mvc.perform(get(BASE + "?" + consulta).cookie(token(admin))).andExpect(status().isBadRequest());
        for (String cuerpo : List.of("{}", "{\"rol\":\"ROOT\"}", "{\"rol\":\"\"}", "{"))
            mvc.perform(escritura(patch(BASE + "/" + alumno.getId() + "/rol"), token(admin), cuerpo))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("DATOS_NO_VALIDOS"));
        mvc.perform(escritura(patch(BASE + "/" + alumno.getId() + "/activo"), token(admin), "{}"))
            .andExpect(status().isBadRequest());
        mvc.perform(escritura(patch(BASE + "/999999/activo"), token(admin), "{\"activo\":false}"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.codigo").value("USUARIO_NO_ENCONTRADO"));
        mvc.perform(escritura(patch(BASE + "/abc/rol"), token(admin), "{\"rol\":\"ADMIN\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test void swaggerDocumentaLasOperacionesYLosErrores() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['" + BASE + "'].get.parameters[?(@.name == 'q')]").isNotEmpty())
            .andExpect(jsonPath("$.paths['" + BASE + "/{id}/activo'].patch").exists())
            .andExpect(jsonPath("$.paths['" + BASE + "/{id}/rol'].patch.responses['409']").exists())
            .andExpect(jsonPath("$.paths['" + BASE + "/{id}/rol'].patch.responses['403']").exists())
            .andExpect(jsonPath("$.components.schemas.Cuenta.properties.passwordHash").doesNotExist());
    }
}
