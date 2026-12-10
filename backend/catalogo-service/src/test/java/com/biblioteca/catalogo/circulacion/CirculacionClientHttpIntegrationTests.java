package com.biblioteca.catalogo.circulacion;

import com.biblioteca.catalogo.EjemplarConPrestamoActivoException;
import com.biblioteca.catalogo.circulacion.ServidorHttpFalso.Respuesta;
import java.net.ServerSocket;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Contrato Catálogo → Préstamos (lado consumidor): el cliente real (RestClient + @HttpExchange) contra un
 * servidor HTTP de verdad. Las peticiones y respuestas JSON son las mismas que comprueba prestamos-service en
 * CirculacionInternaIntegrationTests (lado proveedor).
 */
class CirculacionClientHttpIntegrationTests {

    static ServidorHttpFalso servidor;
    static CirculacionRemota circulacion;

    @BeforeAll
    static void arrancar() throws Exception {
        servidor = new ServidorHttpFalso();
        circulacion = new CirculacionRemota(CirculacionClientConfig.crear(servidor.url(), Duration.ofSeconds(1),
            Duration.ofMillis(400), "token-interno"));
    }

    @AfterAll
    static void parar() {
        servidor.close();
    }

    @Test
    void altaEnviaLibroActivoEstadoYCodigoConElTokenInterno() {
        servidor.responder(p -> Respuesta.json(
            "{\"ejemplarId\":10,\"libroId\":3,\"activo\":true,\"estado\":\"PRESTADO\",\"version\":1}"));

        EstadoCirculacion estado = circulacion.actualizarEjemplar(10, 3, true, "PRESTADO", "EJ-10");

        assertEquals(new EstadoCirculacion(10, 3, true, "PRESTADO", 1), estado);
        var peticion = servidor.recibidas().getFirst();
        assertEquals("PUT", peticion.metodo());
        assertEquals("/internal/ejemplares/10", peticion.ruta());
        assertEquals("token-interno", peticion.token());
        assertEquals("{\"libroId\":3,\"activo\":true,\"estado\":\"PRESTADO\",\"codigo\":\"EJ-10\"}", peticion.cuerpo());
    }

    @Test
    void retiradaSinEstadoManual() {
        servidor.responder(p -> Respuesta.json(
            "{\"ejemplarId\":10,\"libroId\":3,\"activo\":false,\"estado\":\"DISPONIBLE\",\"version\":2}"));
        assertFalse(circulacion.actualizarEjemplar(10, 3, false, null, "EJ-10").activo());
        assertEquals("{\"libroId\":3,\"activo\":false,\"estado\":null,\"codigo\":\"EJ-10\"}",
            servidor.recibidas().getFirst().cuerpo());
    }

    @Test
    void conflictoEsEjemplarConPrestamoActivo() {
        servidor.responder(p -> new Respuesta(409, "{\"codigo\":\"EJEMPLAR_CON_PRESTAMO_ACTIVO\"}", 0));
        var retirar = assertThrows(EjemplarConPrestamoActivoException.class,
            () -> circulacion.actualizarEjemplar(10, 3, false, null, "EJ-10"));
        assertEquals("No se puede retirar un ejemplar con un préstamo activo.", retirar.getMessage());
        var editar = assertThrows(EjemplarConPrestamoActivoException.class,
            () -> circulacion.actualizarEjemplar(10, 3, true, "DISPONIBLE", "EJ-10"));
        assertEquals("No se puede cambiar el estado de un ejemplar con un préstamo activo.", editar.getMessage());
    }

    @Test
    void retiradaDeLibro() {
        servidor.responder(p -> Respuesta.json("{\"ejemplares\":2}"));
        circulacion.retirarLibro(3);
        var peticion = servidor.recibidas().getFirst();
        assertEquals("PUT", peticion.metodo());
        assertEquals("/internal/libros/3/retirada", peticion.ruta());
        assertEquals("token-interno", peticion.token());
    }

    @Test
    void erroresYRespuestasVaciasSonServicioNoDisponible() {
        for (int estado : new int[]{500, 503, 401, 400}) {
            servidor.responder(p -> Respuesta.estado(estado));
            var error = assertThrows(ServicioNoDisponibleException.class,
                () -> circulacion.actualizarEjemplar(1, 1, true, null, "EJ"));
            assertEquals("préstamos", error.getServicio());
            assertThrows(ServicioNoDisponibleException.class, () -> circulacion.retirarLibro(1));
        }
        servidor.responder(p -> Respuesta.json("null"));
        assertThrows(ServicioNoDisponibleException.class, () -> circulacion.actualizarEjemplar(1, 1, true, null, "EJ"));
    }

    @Test
    void respuestaLentaSuperaElTimeoutDeLectura() {
        servidor.responder(p -> Respuesta.lenta(1_500));
        long inicio = System.nanoTime();
        assertThrows(ServicioNoDisponibleException.class, () -> circulacion.actualizarEjemplar(1, 1, true, null, "EJ"));
        assertTrue(Duration.ofNanos(System.nanoTime() - inicio).toMillis() < 1_400);
    }

    @Test
    void servicioApagadoEsServicioNoDisponible() throws Exception {
        int puertoLibre;
        try (ServerSocket socket = new ServerSocket(0)) {
            puertoLibre = socket.getLocalPort();
        }
        var apagado = new CirculacionRemota(CirculacionClientConfig.crear("http://127.0.0.1:" + puertoLibre,
            Duration.ofMillis(500), Duration.ofMillis(500), null));
        assertThrows(ServicioNoDisponibleException.class, () -> apagado.retirarLibro(1));
    }
}
