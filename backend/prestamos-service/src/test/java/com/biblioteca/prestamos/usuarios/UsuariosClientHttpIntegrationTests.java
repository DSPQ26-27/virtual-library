package com.biblioteca.prestamos.usuarios;

import com.biblioteca.prestamos.usuarios.UsuariosFalsoHttp.Respuesta;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Cliente real (RestClient + @HttpExchange) contra un servidor HTTP de verdad: respuestas, errores y timeouts. */
class UsuariosClientHttpIntegrationTests {

    static UsuariosFalsoHttp servidor;
    static UsuariosRemotos usuarios;

    @BeforeAll
    static void arrancar() throws Exception {
        servidor = new UsuariosFalsoHttp();
        usuarios = new UsuariosRemotos(UsuariosClientConfig.crear(servidor.url(), Duration.ofSeconds(1),
            Duration.ofMillis(400), "token-interno"));
    }

    @AfterAll
    static void parar() {
        servidor.close();
    }

    @Test
    void estadoEnviaElTokenInternoYLeeLaRespuesta() {
        servidor.responder(p -> Respuesta.json("{\"id\":7,\"activo\":true,\"rol\":\"STUDENT\"}"));

        EstadoUsuario estado = usuarios.estado(7).orElseThrow();

        assertEquals(new EstadoUsuario(7, true, "STUDENT"), estado);
        assertTrue(estado.esEstudianteActivo());
        var peticion = servidor.recibidas().getFirst();
        assertEquals("GET", peticion.metodo());
        assertEquals("/internal/usuarios/7/estado", peticion.ruta());
        assertEquals("token-interno", peticion.token());
    }

    @Test
    void usuarioInexistenteEsVacio() {
        servidor.responder(p -> Respuesta.estado(404));
        assertTrue(usuarios.estado(8).isEmpty());
    }

    @Test
    void loteEnUnaSolaLlamadaSinDuplicados() {
        servidor.responder(p -> Respuesta.json(
            "[{\"id\":1,\"activo\":true,\"rol\":\"STUDENT\"},{\"id\":3,\"activo\":false,\"rol\":\"STUDENT\"}]"));

        Map<Long, EstadoUsuario> estados = usuarios.estados(List.of(1L, 2L, 3L, 1L));

        assertEquals(2, estados.size());
        assertFalse(estados.get(3L).activo());
        assertEquals(1, servidor.recibidas().size());
        var peticion = servidor.recibidas().getFirst();
        assertEquals("POST", peticion.metodo());
        assertEquals("/internal/usuarios/estado", peticion.ruta());
        assertEquals("{\"ids\":[1,2,3]}", peticion.cuerpo());
        assertEquals(Map.of(), usuarios.estados(List.of()), "Sin ids no se llama a Usuarios");
        assertEquals(1, servidor.recibidas().size());
    }

    @Test
    void erroresDelServicioSonServicioNoDisponible() {
        for (int estado : new int[]{500, 503, 401}) {
            servidor.responder(p -> Respuesta.estado(estado));
            var error = assertThrows(ServicioNoDisponibleException.class, () -> usuarios.estado(1));
            assertEquals("usuarios", error.getServicio());
            assertThrows(ServicioNoDisponibleException.class, () -> usuarios.estados(List.of(1L)));
        }
        servidor.responder(p -> Respuesta.json("null"));
        assertThrows(ServicioNoDisponibleException.class, () -> usuarios.estado(1));
        assertThrows(ServicioNoDisponibleException.class, () -> usuarios.estados(List.of(1L)));
    }

    @Test
    void respuestaLentaSuperaElTimeoutDeLectura() {
        servidor.responder(p -> Respuesta.lenta(1_500));
        long inicio = System.nanoTime();
        assertThrows(ServicioNoDisponibleException.class, () -> usuarios.estado(1));
        assertTrue(Duration.ofNanos(System.nanoTime() - inicio).toMillis() < 1_400,
            "Debe cortar por el timeout de lectura, no esperar a la respuesta");
    }

    @Test
    void servicioApagadoEsServicioNoDisponible() throws Exception {
        int puertoLibre;
        try (ServerSocket socket = new ServerSocket(0)) {
            puertoLibre = socket.getLocalPort();
        }
        var apagado = new UsuariosRemotos(UsuariosClientConfig.crear("http://127.0.0.1:" + puertoLibre,
            Duration.ofMillis(500), Duration.ofMillis(500), null));
        assertThrows(ServicioNoDisponibleException.class, () -> apagado.estado(1));
    }

    @Test
    void resumenesUsanApiInternaConTokenYUnLoteSinDuplicados() {
        servidor.responder(p -> Respuesta.json("[{\"id\":1,\"nombre\":\"Ana\",\"email\":\"ana@example.com\"}]"));
        var resumenes = usuarios.resumenes(List.of(1L, 2L, 1L));
        assertEquals(new UsuarioResumen(1, "Ana", "ana@example.com"), resumenes.get(1L));
        assertFalse(resumenes.containsKey(2L));
        var peticion = servidor.recibidas().getFirst();
        assertEquals("POST", peticion.metodo());
        assertEquals("/internal/usuarios/resumen", peticion.ruta());
        assertEquals("token-interno", peticion.token());
        assertEquals("{\"ids\":[1,2]}", peticion.cuerpo());
        assertTrue(usuarios.resumenes(List.of()).isEmpty());
        assertEquals(1, servidor.recibidas().size());
    }

    @Test
    void resumenesFallidosLentosOMalFormadosSeDegradanSinAfectarElEstado() {
        for (Respuesta respuesta : new Respuesta[]{Respuesta.estado(503), Respuesta.estado(401),
                Respuesta.lenta(1500), Respuesta.json("null"), Respuesta.json("[null]"),
                Respuesta.json("[{\"id\":1,\"nombre\":\"\",\"email\":\"ana@example.com\"}]")}) {
            servidor.responder(p -> respuesta);
            assertTrue(usuarios.resumenes(List.of(1L)).isEmpty());
        }
    }
}
