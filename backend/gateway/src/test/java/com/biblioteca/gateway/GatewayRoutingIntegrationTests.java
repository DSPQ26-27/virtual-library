package com.biblioteca.gateway;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.*;

/** Enrutado del gateway contra cuatro servicios simulados (Usuarios, Catálogo, Préstamos e Importación). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayRoutingIntegrationTests {

    static final BackendFalso USUARIOS = arrancar("usuarios");
    static final BackendFalso CATALOGO = arrancar("catalogo");
    static final BackendFalso IMPORTACION = arrancar("importacion");
    static final BackendFalso PRESTAMOS = arrancar("prestamos");

    static BackendFalso arrancar(String nombre) {
        try {
            return new BackendFalso(nombre);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @DynamicPropertySource
    static void destinos(DynamicPropertyRegistry registro) {
        registro.add("servicios.usuarios.url", USUARIOS::url);
        registro.add("servicios.catalogo.url", CATALOGO::url);
        registro.add("servicios.importacion.url", IMPORTACION::url);
        registro.add("servicios.prestamos.url", PRESTAMOS::url);
    }

    @AfterAll
    static void parar() {
        USUARIOS.close();
        CATALOGO.close();
        IMPORTACION.close();
        PRESTAMOS.close();
    }

    @LocalServerPort int puerto;
    final HttpClient cliente = HttpClient.newHttpClient();

    @BeforeEach
    void limpiar() {
        USUARIOS.limpiar();
        CATALOGO.limpiar();
        IMPORTACION.limpiar();
        PRESTAMOS.limpiar();
    }

    private HttpResponse<String> get(String ruta) throws Exception {
        return cliente.send(HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta)).GET().build(),
            HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void autenticacionYUsuariosVanAlServicioDeUsuarios() throws Exception {
        for (String ruta : new String[]{"/api/auth/csrf", "/api/auth/me", "/api/usuarios/7"}) {
            HttpResponse<String> respuesta = get(ruta);
            assertEquals(200, respuesta.statusCode(), ruta);
            assertTrue(respuesta.body().contains("\"servicio\":\"usuarios\""), ruta);
        }
        assertEquals(3, USUARIOS.recibidas().size());
        assertTrue(PRESTAMOS.recibidas().isEmpty());
    }

    @Test
    void librosCategoriasEjemplaresYMateriasVanAlCatalogo() throws Exception {
        for (String ruta : new String[]{"/api/libros?q=java&page=0", "/api/libros", "/api/libros/categorias",
                "/api/libros/5", "/api/libros/5/ejemplares", "/api/materias", "/api/materias/12"}) {
            HttpResponse<String> respuesta = get(ruta);
            assertEquals(200, respuesta.statusCode(), ruta);
            assertTrue(respuesta.body().contains("\"servicio\":\"catalogo\""), ruta);
        }
        assertEquals("/api/libros?q=java&page=0", CATALOGO.recibidas().getFirst().ruta());
        assertTrue(PRESTAMOS.recibidas().isEmpty());
        assertTrue(IMPORTACION.recibidas().isEmpty());
    }

    @Test
    void estadisticasVanAPrestamosConservandoLaSesion() throws Exception {
        for (String ruta : new String[]{"/api/prestamos/estadisticas/resumen", "/api/prestamos/estadisticas/libros-mas-prestados"}) {
            var respuesta = cliente.send(HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta))
                .header("Cookie", "BIBLIOTECA_TOKEN=token-prueba").GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, respuesta.statusCode());
            assertTrue(respuesta.body().contains("\"servicio\":\"prestamos\""));
            assertEquals(ruta, PRESTAMOS.recibidas().getLast().ruta());
            assertEquals("BIBLIOTECA_TOKEN=token-prueba", PRESTAMOS.recibidas().getLast().cabecera("Cookie"));
        }
        assertEquals(2, PRESTAMOS.recibidas().size());
        assertTrue(CATALOGO.recibidas().isEmpty()); assertTrue(USUARIOS.recibidas().isEmpty());
    }

    @Test
    void importacionesVanAlServicioDeImportacion() throws Exception {
        for (String ruta : new String[]{"/api/importaciones", "/api/importaciones/3"}) {
            HttpResponse<String> respuesta = get(ruta);
            assertEquals(200, respuesta.statusCode(), ruta);
            assertTrue(respuesta.body().contains("\"servicio\":\"importacion\""), ruta);
        }
        HttpResponse<String> lanzar = cliente.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + puerto + "/api/importaciones"))
            .header("X-CSRF-TOKEN", "t").POST(HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString());
        assertEquals(200, lanzar.statusCode());
        assertEquals("POST", IMPORTACION.recibidas().getLast().metodo());
        assertEquals("t", IMPORTACION.recibidas().getLast().cabecera("X-CSRF-TOKEN"));
        assertTrue(CATALOGO.recibidas().isEmpty());
        assertTrue(PRESTAMOS.recibidas().isEmpty());
    }

    @Test
    void prefijosParecidosNoSeConfunden() throws Exception {
        for (String ruta : new String[]{"/api/librosx", "/api/materiasx", "/api/importacionesx", "/api/prestamosx",
                "/api/esperax", "/api/avisosx", "/api/adminx", "/api/admin/configuracion-prestamosx"}) {
            assertEquals(404, get(ruta).statusCode(), ruta);
        }
        assertTrue(CATALOGO.recibidas().isEmpty());
        assertTrue(IMPORTACION.recibidas().isEmpty());
        assertTrue(PRESTAMOS.recibidas().isEmpty());
    }

    @Test
    void prestamosEsperaYOpenApiVanAlServicioDePrestamos() throws Exception {
        for (String ruta : new String[]{"/api/prestamos/mios", "/api/prestamos", "/api/espera/mias", "/api/espera",
                "/api/avisos", "/api/admin/configuracion-prestamos", "/v3/api-docs", "/v3/api-docs/swagger-config",
                "/swagger-ui/index.html", "/swagger-ui.html"}) {
            HttpResponse<String> respuesta = get(ruta);
            assertEquals(200, respuesta.statusCode(), ruta);
            assertTrue(respuesta.body().contains("\"servicio\":\"prestamos\""), ruta);
        }
        assertEquals("/api/prestamos/mios", PRESTAMOS.recibidas().getFirst().ruta());
        assertTrue(USUARIOS.recibidas().isEmpty());
        assertTrue(CATALOGO.recibidas().isEmpty());
        assertTrue(IMPORTACION.recibidas().isEmpty());
    }

    @Test
    void supervisionConservaFiltrosPaginacionOrdenYCookies() throws Exception {
        String ruta = "/api/prestamos?estado=VENCIDO&page=2&size=20&sort=fechaPrestamo,desc";
        var respuesta = cliente.send(HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta))
            .header("Cookie", "BIBLIOTECA_TOKEN=personal").GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, respuesta.statusCode());
        var recibida = PRESTAMOS.recibidas().getFirst();
        assertEquals("/api/prestamos", URI.create(recibida.ruta()).getPath());
        assertEquals(URI.create(ruta).getQuery(), URI.create(recibida.ruta()).getQuery());
        assertEquals("GET", recibida.metodo());
        assertEquals("BIBLIOTECA_TOKEN=personal", recibida.cabecera("Cookie"));
        assertTrue(USUARIOS.recibidas().isEmpty());
        assertTrue(CATALOGO.recibidas().isEmpty());
    }

    @Test
    void marcarAvisosReenviaPatchCookiesYCsrfAlServicioDePrestamos() throws Exception {
        for (String ruta : new String[]{"/api/avisos/7/leido", "/api/avisos/leidos"}) {
            var respuesta = cliente.send(HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta))
                .header("Cookie", "BIBLIOTECA_TOKEN=estudiante; XSRF-TOKEN=csrf")
                .header("X-CSRF-TOKEN", "csrf-enmascarado")
                .method("PATCH", HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, respuesta.statusCode());
            var recibida = PRESTAMOS.recibidas().getLast();
            assertEquals(ruta, recibida.ruta()); assertEquals("PATCH", recibida.metodo());
            assertEquals("BIBLIOTECA_TOKEN=estudiante; XSRF-TOKEN=csrf", recibida.cabecera("Cookie"));
            assertEquals("csrf-enmascarado", recibida.cabecera("X-CSRF-TOKEN"));
        }
        assertTrue(USUARIOS.recibidas().isEmpty()); assertTrue(CATALOGO.recibidas().isEmpty());
    }

    @Test
    void sinDestinoPorDefectoUnaRutaDesconocidaDaUn404DelGateway() throws Exception {
        for (String ruta : new String[]{"/api/authors", "/api/admin/usuarios", "/api", "/api/"}) {
            HttpResponse<String> respuesta = get(ruta);
            assertEquals(404, respuesta.statusCode(), ruta);
            if (!ruta.equals("/api")) {
                assertTrue(respuesta.body().contains("NO_ENCONTRADO"), ruta);
            }
        }
        assertTrue(USUARIOS.recibidas().isEmpty());
        assertTrue(CATALOGO.recibidas().isEmpty());
        assertTrue(IMPORTACION.recibidas().isEmpty());
        assertTrue(PRESTAMOS.recibidas().isEmpty());
    }

    @Test
    void cookiesYCabeceraCsrfPasanSinCambios() throws Exception {
        HttpRequest peticion = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + "/api/prestamos"))
            .header("Cookie", "BIBLIOTECA_TOKEN=jwt-de-prueba; XSRF-TOKEN=tok")
            .header("X-CSRF-TOKEN", "tok-enmascarado")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"libroId\":3}"))
            .build();
        HttpResponse<String> respuesta = cliente.send(peticion, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, respuesta.statusCode());
        var recibida = PRESTAMOS.recibidas().getFirst();
        assertEquals("POST", recibida.metodo());
        assertEquals("{\"libroId\":3}", recibida.cuerpo());
        assertEquals("BIBLIOTECA_TOKEN=jwt-de-prueba; XSRF-TOKEN=tok", recibida.cabecera("Cookie"));
        assertEquals("tok-enmascarado", recibida.cabecera("X-CSRF-TOKEN"));
        assertEquals(java.util.List.of("XSRF-TOKEN=abc123; Path=/; SameSite=Lax", "BIBLIOTECA_TOKEN=jwt; Path=/; HttpOnly"),
            respuesta.headers().allValues("Set-Cookie"));
    }

    @Test
    void loginPorPostLlegaAUsuariosYDevuelveSusCookies() throws Exception {
        HttpRequest peticion = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + "/api/auth/login"))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("X-CSRF-TOKEN", "t")
            .POST(HttpRequest.BodyPublishers.ofString("username=a%40b.c&password=x"))
            .build();
        HttpResponse<String> respuesta = cliente.send(peticion, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, respuesta.statusCode());
        assertEquals("username=a%40b.c&password=x", USUARIOS.recibidas().getFirst().cuerpo());
        assertTrue(respuesta.headers().allValues("Set-Cookie").stream().anyMatch(c -> c.startsWith("BIBLIOTECA_TOKEN=")));
    }

    @Test
    void laApiInternaNoSeExpone() throws Exception {
        for (String ruta : new String[]{"/internal", "/internal/usuarios/1/estado", "/internal/ejemplares/estado",
                "/internal/importacion/recuento", "/internal/libros/3/retirada"}) {
            HttpResponse<String> respuesta = get(ruta);
            assertEquals(404, respuesta.statusCode(), ruta);
            assertTrue(respuesta.headers().firstValue("Content-Type").orElseThrow().startsWith("application/problem+json"));
            assertTrue(respuesta.body().contains("NO_ENCONTRADO"));
        }
        HttpResponse<String> post = cliente.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + puerto + "/internal/usuarios/estado"))
            .header("X-Internal-Token", "lo-que-sea").POST(HttpRequest.BodyPublishers.ofString("{\"ids\":[1]}")).build(),
            HttpResponse.BodyHandlers.ofString());
        assertEquals(404, post.statusCode());
        assertTrue(USUARIOS.recibidas().isEmpty());
        assertTrue(CATALOGO.recibidas().isEmpty());
        assertTrue(IMPORTACION.recibidas().isEmpty());
        assertTrue(PRESTAMOS.recibidas().isEmpty());
    }

    @Test
    void saludDelGatewayConElEstadoDeCadaServicio() throws Exception {
        HttpResponse<String> respuesta = get("/api/health");
        assertEquals(200, respuesta.statusCode());
        assertTrue(respuesta.body().contains("\"estado\":\"UP\""), respuesta.body());
        assertTrue(respuesta.body().contains("\"servicio\":\"gateway\""));
        assertTrue(respuesta.body().contains(
            "\"servicios\":{\"usuarios\":\"UP\",\"catalogo\":\"UP\",\"prestamos\":\"UP\",\"importacion\":\"UP\"}"),
            respuesta.body());
        assertEquals("/actuator/health", PRESTAMOS.recibidas().getFirst().ruta());
        assertEquals(200, get("/actuator/health").statusCode());
    }

    @Test
    void erroresDelDestinoSeDevuelvenTalCual() throws Exception {
        assertEquals(404, get("/api/prestamos/no-existe").statusCode());
        assertEquals(404, get("/otra-cosa").statusCode());
        assertEquals(1, PRESTAMOS.recibidas().size());
    }
}
