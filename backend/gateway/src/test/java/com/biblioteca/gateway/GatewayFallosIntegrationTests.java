package com.biblioteca.gateway;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Fallos de comunicación (#105): un servicio parado, un nombre que no existe y un servicio lento dan un
 * 503 SERVICIO_NO_DISPONIBLE con el nombre del servicio; los errores que sí responde un servicio pasan
 * sin cambios y el gateway no reintenta.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.http.clients.connect-timeout=500ms",
    "spring.http.clients.read-timeout=1s",
    "gateway.salud.timeout=500ms"
})
class GatewayFallosIntegrationTests {

    /** Arrancado y parado enseguida: su puerto rechaza conexiones. */
    static final String USUARIOS_PARADO = parado();
    static final BackendFalso PRESTAMOS_LENTO = arrancar("prestamos", 0, 3000);
    static final BackendFalso IMPORTACION_CON_ERRORES = arrancar("importacion", 500, 0);

    static BackendFalso arrancar(String nombre, int estado, long retraso) {
        try {
            return new BackendFalso(nombre, estado, retraso);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    static String parado() {
        BackendFalso backend = arrancar("usuarios", 0, 0);
        String url = backend.url();
        backend.close();
        return url;
    }

    @DynamicPropertySource
    static void destinos(DynamicPropertyRegistry registro) {
        registro.add("servicios.usuarios.url", () -> USUARIOS_PARADO);
        registro.add("servicios.catalogo.url", () -> "http://catalogo-inexistente.invalid:8082");
        registro.add("servicios.prestamos.url", PRESTAMOS_LENTO::url);
        registro.add("servicios.importacion.url", IMPORTACION_CON_ERRORES::url);
    }

    @AfterAll
    static void parar() {
        PRESTAMOS_LENTO.close();
        IMPORTACION_CON_ERRORES.close();
    }

    @LocalServerPort int puerto;
    final HttpClient cliente = HttpClient.newHttpClient();

    @BeforeEach
    void limpiar() {
        PRESTAMOS_LENTO.limpiar();
        IMPORTACION_CON_ERRORES.limpiar();
    }

    private HttpResponse<String> enviar(HttpRequest.Builder peticion) throws Exception {
        return cliente.send(peticion.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder peticion(String ruta) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta)).timeout(Duration.ofSeconds(20));
    }

    private static void assertNoDisponible(HttpResponse<String> respuesta, String servicio, String ruta) {
        assertEquals(503, respuesta.statusCode(), respuesta.body());
        assertTrue(respuesta.headers().firstValue("Content-Type").orElseThrow().startsWith("application/problem+json"));
        assertEquals("5", respuesta.headers().firstValue("Retry-After").orElseThrow());
        assertTrue(respuesta.body().contains("\"codigo\":\"SERVICIO_NO_DISPONIBLE\""), respuesta.body());
        assertTrue(respuesta.body().contains("\"servicio\":\"" + servicio + "\""), respuesta.body());
        assertTrue(respuesta.body().contains("\"instance\":\"" + ruta + "\""), respuesta.body());
        assertTrue(respuesta.body().contains("no está disponible"), respuesta.body());
    }

    @Test
    void servicioParadoDa503ConSuNombre() throws Exception {
        assertNoDisponible(enviar(peticion("/api/auth/me").GET()), "usuarios", "/api/auth/me");
        HttpResponse<String> login = enviar(peticion("/api/auth/login")
            .header("Content-Type", "application/json").header("X-CSRF-TOKEN", "t")
            .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"a@b.c\",\"password\":\"x\"}")));
        assertNoDisponible(login, "usuarios", "/api/auth/login");
    }

    @Test
    void nombreDeServicioDesconocidoDa503() throws Exception {
        assertNoDisponible(enviar(peticion("/api/libros?q=java").GET()), "catalogo", "/api/libros");
    }

    @Test
    void servicioLentoDa503AlAgotarseElTiempoYNoSeReintenta() throws Exception {
        long inicio = System.nanoTime();
        HttpResponse<String> respuesta = enviar(peticion("/api/prestamos")
            .header("Content-Type", "application/json").header("X-CSRF-TOKEN", "t")
            .POST(HttpRequest.BodyPublishers.ofString("{\"libroId\":3}")));
        long milisegundos = Duration.ofNanos(System.nanoTime() - inicio).toMillis();

        assertNoDisponible(respuesta, "prestamos", "/api/prestamos");
        assertTrue(milisegundos < 2900, "debe cortar con el read-timeout de 1 s, tardó " + milisegundos + " ms");
        assertEquals(1, PRESTAMOS_LENTO.recibidas().size(), "un préstamo nunca se repite desde el gateway");
    }

    @Test
    void erroresQueRespondeElServicioPasanSinCambios() throws Exception {
        HttpResponse<String> respuesta = enviar(peticion("/api/importaciones/7").GET());
        assertEquals(500, respuesta.statusCode());
        assertTrue(respuesta.body().contains("\"servicio\":\"importacion\""), respuesta.body());
        assertFalse(respuesta.body().contains("SERVICIO_NO_DISPONIBLE"));
        assertEquals(1, IMPORTACION_CON_ERRORES.recibidas().size());
    }

    @Test
    void lasRutasPropiasDelGatewaySiguenFuncionando() throws Exception {
        assertEquals(404, enviar(peticion("/internal/usuarios/1/estado").GET()).statusCode());
        assertEquals(404, enviar(peticion("/api/desconocida").GET()).statusCode());
    }

    @Test
    void laSaludDelGatewayNoFallaYMarcaLosServiciosCaidos() throws Exception {
        long inicio = System.nanoTime();
        HttpResponse<String> respuesta = enviar(peticion("/api/health").GET());
        long milisegundos = Duration.ofNanos(System.nanoTime() - inicio).toMillis();

        assertEquals(200, respuesta.statusCode());
        assertTrue(respuesta.body().contains("\"estado\":\"DEGRADADO\""), respuesta.body());
        assertTrue(respuesta.body().contains("\"usuarios\":\"DOWN\""), respuesta.body());
        assertTrue(respuesta.body().contains("\"catalogo\":\"DOWN\""), respuesta.body());
        assertTrue(respuesta.body().contains("\"prestamos\":\"DOWN\""), respuesta.body());
        assertTrue(respuesta.body().contains("\"importacion\":\"DOWN\""), respuesta.body());
        assertTrue(milisegundos < 2500, "las comprobaciones van en paralelo con 500 ms, tardó " + milisegundos + " ms");
    }

    @Test
    void soloLosFallosDeTransporteSeTratanComoServicioNoDisponible() {
        assertTrue(RutasGateway.esFalloDeTransporte(new org.springframework.web.client.ResourceAccessException("x")));
        assertTrue(RutasGateway.esFalloDeTransporte(new UncheckedIOException(new java.net.ConnectException("x"))));
        assertFalse(RutasGateway.esFalloDeTransporte(new IllegalStateException("x")));
        assertFalse(RutasGateway.esFalloDeTransporte(new IllegalStateException("x", new IllegalArgumentException())));
    }
}
