package com.biblioteca.usuarios.auth;

import com.biblioteca.usuarios.UsuariosApplication;
import com.biblioteca.comun.seguridad.JwtService;
import com.biblioteca.comun.seguridad.SeguridadProperties;
import com.biblioteca.comun.seguridad.TokenValidado;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = UsuariosApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AuthIntegrationTests {
    static final String JWT = "BIBLIOTECA_TOKEN";
    static final String XSRF = "XSRF-TOKEN";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @Autowired JwtService jwtService;
    @Autowired SeguridadProperties seguridad;
    @LocalServerPort int port;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM usuarios");
        addUser("alumno@example.com", "ESTUDIANTE", true);
    }

    private void addUser(String email, String role, boolean active) {
        jdbc.update("INSERT INTO usuarios(nombre,email,password_hash,rol,activo) VALUES (?,?,?,?,?)",
            "Alumno de prueba", email, passwords.encode("ClavePrueba123!"), role, active);
    }

    /** Token CSRF de la respuesta JSON y cookie XSRF-TOKEN que lo respalda (doble envío). */
    private record Csrf(Cookie cookie, String token) {}

    private Csrf csrf(Cookie... cookies) throws Exception {
        var request = get("/api/auth/csrf");
        if (cookies.length > 0) request.cookie(cookies);
        MvcResult result = mvc.perform(request).andExpect(status().isOk())
            .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
            .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
            .andExpect(cookie().httpOnly(XSRF, true))
            .andExpect(cookie().sameSite(XSRF, "Lax"))
            .andExpect(cookie().path(XSRF, "/"))
            .andReturn();
        assertNull(result.getRequest().getSession(false), "No debe crearse sesión HTTP");
        return new Csrf(result.getResponse().getCookie(XSRF),
            json.readTree(result.getResponse().getContentAsString()).get("token").asString());
    }

    private MvcResult login(Csrf csrf, String email, String password, int expected) throws Exception {
        return mvc.perform(post("/api/auth/login").cookie(csrf.cookie())
            .header("X-CSRF-TOKEN", csrf.token()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of("email", email, "password", password))))
            .andExpect(status().is(expected)).andReturn();
    }

    private Cookie loginCookie() throws Exception {
        Cookie jwt = login(csrf(), "alumno@example.com", "ClavePrueba123!", 200).getResponse().getCookie(JWT);
        assertNotNull(jwt);
        return jwt;
    }

    private static MockHttpServletRequestBuilder conCsrf(MockHttpServletRequestBuilder request, Csrf csrf,
                                                         Cookie... otras) {
        Cookie[] todas = java.util.Arrays.copyOf(otras, otras.length + 1);
        todas[otras.length] = csrf.cookie();
        return request.cookie(todas).header("X-CSRF-TOKEN", csrf.token());
    }

    @Test
    void loginEmiteCookieJwtYMeDevuelveUsuarioSeguro() throws Exception {
        var csrf = csrf();
        var result = login(csrf, " ALUMNO@example.com ", "ClavePrueba123!", 200);
        JsonNode user = json.readTree(result.getResponse().getContentAsString());
        assertTrue(user.get("id").asLong() > 0);
        assertEquals("Alumno de prueba", user.get("nombre").asString());
        assertEquals("alumno@example.com", user.get("email").asString());
        assertEquals("STUDENT", user.get("roles").get(0).asString());
        assertEquals(4, user.size());
        assertNull(result.getRequest().getSession(false), "El login no debe crear sesión HTTP");
        assertNull(result.getResponse().getCookie("JSESSIONID"));

        String setCookie = result.getResponse().getHeaders("Set-Cookie").stream()
            .filter(value -> value.startsWith(JWT + "=")).findFirst().orElseThrow();
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("SameSite=Lax"));
        assertTrue(setCookie.contains("Path=/"));
        assertTrue(setCookie.contains("Max-Age=1800"));
        assertFalse(setCookie.contains("Secure"), "Secure depende de SESSION_COOKIE_SECURE (false en pruebas)");

        Cookie jwt = result.getResponse().getCookie(JWT);
        mvc.perform(get("/api/auth/me").cookie(jwt))
            .andExpect(status().isOk()).andExpect(content().json(user.toString()));

        TokenValidado token = jwtService.validar(jwt.getValue()).orElseThrow();
        assertEquals(user.get("id").asLong(), token.usuario().id());
        assertEquals("alumno@example.com", token.usuario().email());
        assertEquals("STUDENT", token.usuario().rol());
        String claims = new String(Base64.getUrlDecoder().decode(jwt.getValue().split("\\.")[1]),
            StandardCharsets.UTF_8);
        assertFalse(claims.contains("password"), "El token no debe contener la contraseña ni su hash");
        assertFalse(claims.contains("$2"), "El token no debe contener el hash BCrypt");
    }

    @Test
    void invalidCredentialsShareGenericMessageAndDoNotAuthenticate() throws Exception {
        for (String[] pair : new String[][]{{"alumno@example.com", "incorrecta"},
            {"noexiste@example.com", "ClavePrueba123!"}}) {
            var csrf = csrf();
            var result = login(csrf, pair[0], pair[1], 401);
            assertEquals("Correo o contraseña incorrectos.",
                json.readTree(result.getResponse().getContentAsString()).get("message").asString());
            assertNull(result.getResponse().getCookie(JWT), "No debe emitirse token con credenciales erróneas");
            mvc.perform(get("/api/auth/me").cookie(csrf.cookie())).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void disabledAndUnknownRoleAccountsCannotLogin() throws Exception {
        addUser("inactivo@example.com", "STUDENT", false);
        addUser("sinrol@example.com", "OTHER", true);
        assertNull(login(csrf(), "inactivo@example.com", "ClavePrueba123!", 401).getResponse().getCookie(JWT));
        assertNull(login(csrf(), "sinrol@example.com", "ClavePrueba123!", 401).getResponse().getCookie(JWT));
    }

    @Test
    void ambiguousEmailCannotLogin() throws Exception {
        addUser("ALUMNO@example.com", "STUDENT", true);
        login(csrf(), "alumno@example.com", "ClavePrueba123!", 401);
    }

    @Test
    void spanishAndEnglishRolesAreMappedFromDatabase() throws Exception {
        for (String[] pair : new String[][]{{"ESTUDIANTE", "STUDENT"}, {"STUDENT", "STUDENT"},
            {"BIBLIOTECARIO", "LIBRARIAN"}, {"LIBRARIAN", "LIBRARIAN"},
            {"ADMINISTRADOR", "ADMIN"}, {"ADMIN", "ADMIN"}}) {
            jdbc.update("UPDATE usuarios SET rol=?", pair[0]);
            var result = login(csrf(), "alumno@example.com", "ClavePrueba123!", 200);
            assertEquals(pair[1], json.readTree(result.getResponse().getContentAsString())
                .get("roles").get(0).asString());
            assertEquals(pair[1], jwtService.validar(result.getResponse().getCookie(JWT).getValue())
                .orElseThrow().usuario().rol());
        }
    }

    @Test
    void malformedOrInvalidLoginReturns400() throws Exception {
        for (String body : new String[]{"{}", "null", "{", "{\"email\":\"mal\",\"password\":\"x\"}",
            "{\"email\":\"alumno@example.com\",\"password\":\"   \"}"}) {
            var csrf = csrf();
            mvc.perform(conCsrf(post("/api/auth/login"), csrf).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        }
    }

    @Test
    void loginRequiresActualCsrfTokenAndMatchingCookie() throws Exception {
        String body = "{\"email\":\"alumno@example.com\",\"password\":\"ClavePrueba123!\"}";
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isForbidden());
        var csrf = csrf();
        mvc.perform(post("/api/auth/login").cookie(csrf.cookie()).header("X-CSRF-TOKEN", "incorrecto")
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/login").header("X-CSRF-TOKEN", csrf.token())
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        var otro = csrf();
        mvc.perform(post("/api/auth/login").cookie(otro.cookie()).header("X-CSRF-TOKEN", csrf.token())
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
    }

    @Test
    void csrfRotatesOnLoginAndLogoutRevokesToken() throws Exception {
        var before = csrf();
        var login = login(before, "alumno@example.com", "ClavePrueba123!", 200);
        Cookie jwt = login.getResponse().getCookie(JWT);
        Cookie xsrfTrasLogin = login.getResponse().getCookie(XSRF);
        assertNotNull(xsrfTrasLogin, "El login debe borrar la cookie CSRF anterior");
        assertEquals(0, xsrfTrasLogin.getMaxAge());
        // El navegador descarta la cookie CSRF anterior: el token previo ya no sirve.
        mvc.perform(post("/api/auth/logout").cookie(jwt)
            .header("X-CSRF-TOKEN", before.token())).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/me").cookie(jwt)).andExpect(status().isOk());

        var after = csrf(jwt);
        assertNotEquals(before.cookie().getValue(), after.cookie().getValue());
        var logout = mvc.perform(conCsrf(post("/api/auth/logout"), after, jwt))
            .andExpect(status().isNoContent())
            .andExpect(content().string(""))
            .andExpect(cookie().maxAge(JWT, 0))
            .andExpect(cookie().value(JWT, ""))
            .andExpect(cookie().httpOnly(JWT, true))
            .andExpect(cookie().maxAge(XSRF, 0))
            .andReturn();
        assertNull(logout.getRequest().getSession(false));
        mvc.perform(get("/api/auth/me").cookie(jwt)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousMeAndExpiredOrInvalidTokensAreUnauthorized() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.status").value(401))
            .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"))
            .andExpect(jsonPath("$.message").value("Autenticación requerida."));
        Cookie jwt = loginCookie();
        TokenValidado valido = jwtService.validar(jwt.getValue()).orElseThrow();
        String caducado = new JwtService(seguridad,
            Clock.fixed(Instant.now().minus(Duration.ofHours(1)), ZoneOffset.UTC)).emitir(valido.usuario());
        for (String token : new String[]{caducado, "caducada", jwt.getValue() + "x",
            jwt.getValue().substring(0, jwt.getValue().lastIndexOf('.') + 1)}) {
            mvc.perform(get("/api/auth/me").cookie(new Cookie(JWT, token)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
        }
        mvc.perform(get("/api/auth/me").cookie(new Cookie("JSESSIONID", "caducada")))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpointsUseTokenAndCsrfIsStillEnforced() throws Exception {
        Cookie jwt = loginCookie();
        mvc.perform(get("/api/auth/me").cookie(jwt)).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
        var csrf = csrf(jwt);
        // Con token JWT válido pero sin CSRF, las operaciones que modifican estado se rechazan.
        mvc.perform(post("/api/auth/logout").cookie(jwt)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").cookie(jwt, csrf.cookie()).header("X-CSRF-TOKEN", "otro"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/me").cookie(jwt)).andExpect(status().isOk());
    }

    @Test
    void internalEndpointsRequireInternalToken() throws Exception {
        mvc.perform(get("/internal/usuarios/1/estado")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"));
        mvc.perform(get("/internal/usuarios/1/estado").header("X-Internal-Token", "incorrecto"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/usuarios/1/estado").cookie(loginCookie())).andExpect(status().isUnauthorized());
    }

    @Test
    void healthRemainsPublicAndLoggedOutLogoutReturns401WithCsrf() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
        var csrf = csrf();
        mvc.perform(conCsrf(post("/api/auth/logout"), csrf)).andExpect(status().isUnauthorized());
    }

    @Test
    void realHttpCookieRoundTripIssuesTokenAndRejectsItAfterLogout() throws Exception {
        var cookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        try (var client = java.net.http.HttpClient.newBuilder().cookieHandler(cookies).build()) {
            String base = "http://localhost:" + port;
            var csrf = client.send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create(base + "/api/auth/csrf")).GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(200, csrf.statusCode());
            String setCookie = csrf.headers().firstValue("set-cookie").orElseThrow();
            assertTrue(setCookie.startsWith(XSRF + "="));
            assertTrue(setCookie.contains("HttpOnly"));
            assertTrue(setCookie.contains("SameSite=Lax"));
            String originalCookie = setCookie.split(";", 2)[0];
            String token = json.readTree(csrf.body()).get("token").asString();
            var login = client.send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create(base + "/api/auth/login"))
                .header("Content-Type", "application/json").header("X-CSRF-TOKEN", token)
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(
                    "{\"email\":\"alumno@example.com\",\"password\":\"ClavePrueba123!\"}"))
                .build(), java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(200, login.statusCode());
            String loggedInCookie = login.headers().allValues("set-cookie").stream()
                .filter(value -> value.startsWith(JWT + "=")).findFirst().orElseThrow().split(";", 2)[0];
            assertNotEquals(originalCookie, loggedInCookie);
            assertTrue(login.headers().allValues("set-cookie").stream()
                .flatMap(value -> java.net.HttpCookie.parse(value).stream())
                .anyMatch(cookie -> cookie.getName().equals(XSRF) && cookie.hasExpired()),
                "El login debe invalidar la cookie CSRF anterior");
            assertTrue(login.headers().allValues("set-cookie").stream().noneMatch(v -> v.startsWith("JSESSIONID")));
            var me = client.send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create(base + "/api/auth/me")).GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(200, me.statusCode());
            var nextCsrf = client.send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create(base + "/api/auth/csrf")).GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
            String nextToken = json.readTree(nextCsrf.body()).get("token").asString();
            var logout = client.send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create(base + "/api/auth/logout")).header("X-CSRF-TOKEN", nextToken)
                .POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(204, logout.statusCode());
            assertTrue(logout.headers().allValues("set-cookie").stream()
                .flatMap(value -> java.net.HttpCookie.parse(value).stream())
                .anyMatch(cookie -> cookie.getName().equals(JWT) && cookie.hasExpired()),
                "El logout debe emitir una cookie JWT expirada");
            var after = client.send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create(base + "/api/auth/me")).GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(401, after.statusCode());
            try (var attacker = java.net.http.HttpClient.newHttpClient()) {
                for (String stolen : new String[]{originalCookie, loggedInCookie}) {
                    var replay = attacker.send(java.net.http.HttpRequest.newBuilder(
                        java.net.URI.create(base + "/api/auth/me")).header("Cookie", stolen).GET().build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString());
                    assertEquals(401, replay.statusCode(), "Un token robado no debe servir tras el logout");
                }
            }
        }
    }
}
