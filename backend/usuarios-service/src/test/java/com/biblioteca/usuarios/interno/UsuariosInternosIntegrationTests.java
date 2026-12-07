package com.biblioteca.usuarios.interno;

import com.biblioteca.usuarios.UsuariosApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** API interna /internal/usuarios: estado individual, lote y protección con X-Internal-Token. */
@SpringBootTest(classes = UsuariosApplication.class)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class UsuariosInternosIntegrationTests {

    static final String CABECERA = "X-Internal-Token";
    static final String TOKEN = "token-interno-de-pruebas";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    long ana;
    long luis;
    long marta;

    @BeforeEach
    void datos() {
        jdbc.update("DELETE FROM usuarios");
        ana = crear("ana@example.com", "ESTUDIANTE", true);
        luis = crear("luis@example.com", "BIBLIOTECARIO", false);
        marta = crear("marta@example.com", "OTRO", true);
    }

    private long crear(String email, String rol, boolean activo) {
        jdbc.update("INSERT INTO usuarios(nombre, email, password_hash, rol, activo) VALUES (?,?,?,?,?)",
            "Usuario de prueba", email, "hash", rol, activo);
        return jdbc.queryForObject("SELECT id FROM usuarios WHERE email = ?", Long.class, email);
    }

    @Test
    void estadoDeUnUsuarioConRolNormalizado() throws Exception {
        mvc.perform(get("/internal/usuarios/{id}/estado", ana).header(CABECERA, TOKEN))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(ana))
            .andExpect(jsonPath("$.activo").value(true))
            .andExpect(jsonPath("$.rol").value("STUDENT"))
            .andExpect(jsonPath("$.email").doesNotExist())
            .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(get("/internal/usuarios/{id}/estado", luis).header(CABECERA, TOKEN))
            .andExpect(jsonPath("$.activo").value(false))
            .andExpect(jsonPath("$.rol").value("LIBRARIAN"));
        mvc.perform(get("/internal/usuarios/{id}/estado", marta).header(CABECERA, TOKEN))
            .andExpect(jsonPath("$.rol").value(nullValue()));
    }

    @Test
    void usuarioInexistenteDevuelve404ProblemDetail() throws Exception {
        mvc.perform(get("/internal/usuarios/{id}/estado", 999_999).header(CABECERA, TOKEN))
            .andExpect(status().isNotFound())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.codigo").value("USUARIO_NO_ENCONTRADO"));
        mvc.perform(get("/internal/usuarios/abc/estado").header(CABECERA, TOKEN))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.codigo").value("DATOS_NO_VALIDOS"));
    }

    @Test
    void loteDevuelveSoloLosExistentesOrdenadosYSinDuplicados() throws Exception {
        mvc.perform(post("/internal/usuarios/estado").header(CABECERA, TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + luis + "," + ana + ",999999," + ana + "]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[0].id").value(Math.min(ana, luis)))
            .andExpect(jsonPath("$[1].id").value(Math.max(ana, luis)));
        mvc.perform(post("/internal/usuarios/estado").header(CABECERA, TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[]}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void loteNoValidoDevuelve400() throws Exception {
        for (String cuerpo : new String[]{"{}", "{\"ids\":[null]}", "{", "{\"ids\":\"x\"}"}) {
            mvc.perform(post("/internal/usuarios/estado").header(CABECERA, TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_NO_VALIDOS"));
        }
    }

    @Test
    void sinTokenOConTokenIncorrectoSeRechaza() throws Exception {
        mvc.perform(get("/internal/usuarios/{id}/estado", ana)).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
        mvc.perform(get("/internal/usuarios/{id}/estado", ana).header(CABECERA, "incorrecto"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/usuarios/estado").header(CABECERA, "incorrecto")
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1]}"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void resumenesDevuelvenNombresYCorreosSinCredencialesNiDuplicados() throws Exception {
        mvc.perform(post("/internal/usuarios/resumen").header(CABECERA, TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + luis + "," + ana + ",999999," + ana + "]}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[0].id").value(ana))
            .andExpect(jsonPath("$[0].nombre").value("Usuario de prueba"))
            .andExpect(jsonPath("$[0].email").value("ana@example.com"))
            .andExpect(jsonPath("$[1].id").value(luis))
            .andExpect(jsonPath("$[1].email").value("luis@example.com"))
            .andExpect(jsonPath("$[0].passwordHash").doesNotExist())
            .andExpect(jsonPath("$[0].password_hash").doesNotExist())
            .andExpect(jsonPath("$[0].rol").doesNotExist());
        mvc.perform(post("/internal/usuarios/resumen").header(CABECERA, TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[]}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void resumenesExigenTokenInternoYValidanElLote() throws Exception {
        mvc.perform(post("/internal/usuarios/resumen")
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1]}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/usuarios/resumen").header(CABECERA, "incorrecto")
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1]}"))
            .andExpect(status().isUnauthorized());
        for (String cuerpo : new String[]{"{}", "{\"ids\":[null]}", "{\"ids\":\"x\"}",
                "{\"ids\":[" + "1,".repeat(1000) + "1]}"}) {
            mvc.perform(post("/internal/usuarios/resumen").header(CABECERA, TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("DATOS_NO_VALIDOS"));
        }
    }
}
