package com.biblioteca.importacion.catalogo;

import com.biblioteca.importacion.catalogo.ServidorHttpFalso.Respuesta;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Contrato del consumidor con catalogo-service: cliente real contra un servidor HTTP de verdad. Las rutas y
 * los JSON son los que prueba el proveedor en ImportacionInternaIntegrationTests (catalogo-service).
 */
class CatalogoClientHttpIntegrationTests {

    static ServidorHttpFalso servidor;
    static CatalogoRemoto catalogo;

    @BeforeAll
    static void arrancar() throws Exception {
        servidor = new ServidorHttpFalso();
        catalogo = new CatalogoRemoto(CatalogoClientConfig.crear(servidor.url(), Duration.ofSeconds(1),
            Duration.ofMillis(400), "token-interno"));
    }

    @AfterAll
    static void parar() {
        servidor.close();
    }

    @Test
    void loteConElTokenYElCuerpoQueEsperaCatalogo() {
        servidor.responder(p -> Respuesta.json("{\"insertados\":1,\"existentes\":0,\"materiasNuevas\":1,\"relacionesNuevas\":1}"));

        ResultadoLote resultado = catalogo.importarLote(List.of(new LibroImportado("9780000000001", "Título", "Autora",
            null, "Historia", 2001, null, null, "/books/OL1M", "/works/OL1W", List.of("Roma"))));

        assertEquals(new ResultadoLote(1, 0, 1, 1), resultado);
        var peticion = servidor.recibidas().getFirst();
        assertEquals("POST", peticion.metodo());
        assertEquals("/internal/importacion/lotes", peticion.ruta());
        assertEquals("token-interno", peticion.token());
        assertEquals("{\"libros\":[{\"isbn\":\"9780000000001\",\"titulo\":\"Título\",\"autor\":\"Autora\","
            + "\"editorial\":null,\"categoria\":\"Historia\",\"anioPublicacion\":2001,\"descripcion\":null,"
            + "\"portadaUrl\":null,\"openlibraryKey\":\"/books/OL1M\",\"openlibraryWorkKey\":\"/works/OL1W\","
            + "\"materias\":[\"Roma\"]}]}", peticion.cuerpo());
    }

    @Test
    void recuentoYSincronizacion() {
        servidor.responder(p -> Respuesta.json(p.ruta().endsWith("recuento") ? "{\"libros\":100004}" : "{\"ejemplares\":7}"));
        assertEquals(100_004L, catalogo.contarLibros());
        assertEquals(7, catalogo.sincronizarCirculacion());
        assertEquals("GET", servidor.recibidas().get(0).metodo());
        assertEquals("/internal/importacion/recuento", servidor.recibidas().get(0).ruta());
        assertEquals("POST", servidor.recibidas().get(1).metodo());
        assertEquals("/internal/importacion/sincronizacion", servidor.recibidas().get(1).ruta());

        servidor.responder(p -> Respuesta.json("{}"));
        assertThrows(ServicioNoDisponibleException.class, catalogo::contarLibros);
        assertEquals(0, catalogo.sincronizarCirculacion());
    }

    @Test
    void erroresYTimeoutsSonServicioNoDisponible() {
        for (Respuesta respuesta : new Respuesta[]{Respuesta.estado(500), Respuesta.estado(400), Respuesta.estado(401),
                Respuesta.lenta(1_500), Respuesta.json("null")}) {
            servidor.responder(p -> respuesta);
            var error = assertThrows(ServicioNoDisponibleException.class, () -> catalogo.importarLote(List.of()));
            assertEquals("catálogo", error.getServicio());
        }
    }
}
