package com.biblioteca.prestamos.catalogo;

import com.biblioteca.prestamos.usuarios.ServicioNoDisponibleException;
import com.biblioteca.prestamos.usuarios.UsuariosFalsoHttp;
import com.biblioteca.prestamos.usuarios.UsuariosFalsoHttp.Respuesta;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Contrato del consumidor con catalogo-service: cliente real (RestClient + @HttpExchange) contra un servidor
 * HTTP de verdad. Las rutas y los JSON son los que prueba el proveedor en CatalogoInternoIntegrationTests.
 */
class CatalogoClientHttpIntegrationTests {

    static UsuariosFalsoHttp servidor;
    static CatalogoRemoto catalogo;

    @BeforeAll
    static void arrancar() throws Exception {
        servidor = new UsuariosFalsoHttp();
        catalogo = new CatalogoRemoto(CatalogoClientConfig.crear(servidor.url(), Duration.ofSeconds(1),
            Duration.ofMillis(400), "token-interno"));
    }

    @AfterAll
    static void parar() {
        servidor.close();
    }

    @Test
    void resumenEnviaElTokenYLeeLaRespuesta() {
        servidor.responder(p -> Respuesta.json(
            "{\"id\":7,\"titulo\":\"El Quijote\",\"autor\":\"Cervantes\",\"isbn\":\"978\",\"retirado\":false}"));

        LibroResumen libro = catalogo.libro(7).orElseThrow();

        assertEquals(new LibroResumen(7L, "El Quijote", "Cervantes", "978", false), libro);
        var peticion = servidor.recibidas().getFirst();
        assertEquals("GET", peticion.metodo());
        assertEquals("/internal/libros/7/resumen", peticion.ruta());
        assertEquals("token-interno", peticion.token());
    }

    @Test
    void libroInexistenteEsVacioYLosErroresSon503() {
        servidor.responder(p -> Respuesta.estado(404));
        assertTrue(catalogo.libro(8).isEmpty());
        for (int estado : new int[]{500, 503, 401}) {
            servidor.responder(p -> Respuesta.estado(estado));
            var error = assertThrows(ServicioNoDisponibleException.class, () -> catalogo.libro(1));
            assertEquals("catálogo", error.getServicio());
        }
        servidor.responder(p -> Respuesta.json("null"));
        assertThrows(ServicioNoDisponibleException.class, () -> catalogo.libro(1));
        servidor.responder(p -> Respuesta.lenta(1_500));
        assertThrows(ServicioNoDisponibleException.class, () -> catalogo.libro(1));
    }

    @Test
    void titulosEnUnaSolaLlamadaSinDuplicados() {
        servidor.responder(p -> Respuesta.json("[{\"id\":1,\"titulo\":\"Uno\",\"autor\":\"A\",\"isbn\":null,"
            + "\"retirado\":false},{\"id\":3,\"titulo\":\"Tres\",\"autor\":\"B\",\"isbn\":null,\"retirado\":true}]"));

        var titulos = catalogo.titulos(List.of(1L, 2L, 3L, 1L));

        assertTrue(titulos.completos());
        assertEquals("Uno", titulos.de(1L));
        assertNull(titulos.de(2L));
        assertEquals("Tres", titulos.de(3L));
        var peticion = servidor.recibidas().getFirst();
        assertEquals("POST", peticion.metodo());
        assertEquals("/internal/libros/resumen", peticion.ruta());
        assertEquals("{\"ids\":[1,2,3]}", peticion.cuerpo());
        assertTrue(catalogo.titulos(List.of()).completos(), "Sin ids no se llama a Catálogo");
        assertEquals(1, servidor.recibidas().size());
    }

    @Test
    void titulosSeDegradanSiCatalogoFallaOTarda() {
        for (Respuesta respuesta : new Respuesta[]{Respuesta.estado(500), Respuesta.lenta(1_500), Respuesta.json("null")}) {
            servidor.responder(p -> respuesta);
            var titulos = catalogo.titulos(List.of(1L));
            assertFalse(titulos.completos());
            assertNull(titulos.de(1L));
        }
    }

    @Test
    void avisosDelOutboxSeEnvianEnLote() {
        servidor.responder(p -> Respuesta.json("{\"aplicados\":2}"));

        catalogo.enviarEstados(List.of(new AvisoEstado(5, "PRESTADO", 3), new AvisoEstado(6, "DISPONIBLE", 1)));

        var peticion = servidor.recibidas().getFirst();
        assertEquals("PUT", peticion.metodo());
        assertEquals("/internal/ejemplares/estado", peticion.ruta());
        assertEquals("[{\"ejemplarId\":5,\"estado\":\"PRESTADO\",\"version\":3},"
            + "{\"ejemplarId\":6,\"estado\":\"DISPONIBLE\",\"version\":1}]", peticion.cuerpo());
        servidor.responder(p -> Respuesta.estado(503));
        assertThrows(ServicioNoDisponibleException.class,
            () -> catalogo.enviarEstados(List.of(new AvisoEstado(5, "PRESTADO", 3))));
    }
}
