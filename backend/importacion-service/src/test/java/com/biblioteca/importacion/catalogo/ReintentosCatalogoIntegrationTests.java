package com.biblioteca.importacion.catalogo;

import com.biblioteca.importacion.catalogo.ServidorHttpFalso.Respuesta;
import com.biblioteca.importacion.config.ResilienciaConfig;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import static org.junit.jupiter.api.Assertions.*;

/** Reintentos de Importación → Catálogo (#105): llamadas idempotentes, hasta dos reintentos ante fallos transitorios. */
class ReintentosCatalogoIntegrationTests {

    static ServidorHttpFalso servidor;
    static AnnotationConfigApplicationContext contexto;
    static CatalogoRemoto catalogo;

    @BeforeAll
    static void arrancar() throws Exception {
        servidor = new ServidorHttpFalso();
        contexto = new AnnotationConfigApplicationContext();
        contexto.getEnvironment().getPropertySources().addFirst(new MapPropertySource("pruebas",
            Map.of("servicios.catalogo.reintento-espera-ms", "10")));
        contexto.register(ResilienciaConfig.class);
        contexto.registerBean(CatalogoRemoto.class, () -> new CatalogoRemoto(CatalogoClientConfig.crear(
            servidor.url(), Duration.ofSeconds(1), Duration.ofMillis(300), "token")));
        contexto.refresh();
        catalogo = contexto.getBean(CatalogoRemoto.class);
    }

    @AfterAll
    static void parar() {
        contexto.close();
        servidor.close();
    }

    private static final List<LibroImportado> LOTE = List.of(new LibroImportado("9780000000001", "Título", "Autora",
        null, "Historia", 2001, null, null, "/books/OL1M", "/works/OL1W", List.of("Roma")));

    @Test
    void unLoteSeRepiteHastaDosVecesYElTerceroFunciona() {
        AtomicInteger llamadas = new AtomicInteger();
        servidor.responder(p -> switch (llamadas.getAndIncrement()) {
            case 0 -> Respuesta.estado(502);
            case 1 -> Respuesta.lenta(1500);
            default -> Respuesta.json("{\"insertados\":1,\"existentes\":0,\"materiasNuevas\":1,\"relacionesNuevas\":1}");
        });

        assertEquals(new ResultadoLote(1, 0, 1, 1), catalogo.importarLote(LOTE));
        assertEquals(3, servidor.recibidas().size());
    }

    @Test
    void recuentoYSincronizacionTambienSeRepiten() {
        AtomicInteger llamadas = new AtomicInteger();
        servidor.responder(p -> llamadas.getAndIncrement() == 0 ? Respuesta.estado(503) : Respuesta.json("{\"libros\":42}"));
        assertEquals(42, catalogo.contarLibros());
        assertEquals(2, servidor.recibidas().size());

        AtomicInteger otras = new AtomicInteger();
        servidor.responder(p -> otras.getAndIncrement() == 0 ? Respuesta.estado(504) : Respuesta.json("{\"ejemplares\":3}"));
        assertEquals(3, catalogo.sincronizarCirculacion());
        assertEquals(2, servidor.recibidas().size());
    }

    @Test
    void unFalloPersistenteAcabaEnServicioNoDisponibleTrasTresIntentos() {
        servidor.responder(p -> Respuesta.estado(503));
        var error = assertThrows(ServicioNoDisponibleException.class, () -> catalogo.importarLote(LOTE));
        assertEquals("catálogo", error.getServicio());
        assertEquals(3, servidor.recibidas().size());
    }

    @Test
    void losErroresQueNoSonTransitoriosNoSeRepiten() {
        for (int estado : new int[]{400, 401, 413, 500}) {
            servidor.responder(p -> Respuesta.estado(estado));
            assertThrows(ServicioNoDisponibleException.class, () -> catalogo.importarLote(LOTE));
            assertEquals(1, servidor.recibidas().size(), "HTTP " + estado);
        }
        servidor.responder(p -> Respuesta.json("{}"));
        assertThrows(ServicioNoDisponibleException.class, () -> catalogo.contarLibros());
        assertEquals(1, servidor.recibidas().size(), "respuesta sin «libros»: no es transitorio");
    }
}
