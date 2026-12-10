package com.biblioteca.catalogo.circulacion;

import com.biblioteca.catalogo.EjemplarConPrestamoActivoException;
import com.biblioteca.catalogo.circulacion.ServidorHttpFalso.Respuesta;
import com.biblioteca.catalogo.config.ResilienciaConfig;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import static org.junit.jupiter.api.Assertions.*;

/** Reintentos de Catálogo → Préstamos (#105): PUT idempotentes, repetidos una vez solo ante fallos transitorios. */
class ReintentosCirculacionIntegrationTests {

    static ServidorHttpFalso servidor;
    static AnnotationConfigApplicationContext contexto;
    static CirculacionRemota circulacion;

    @BeforeAll
    static void arrancar() throws Exception {
        servidor = new ServidorHttpFalso();
        contexto = new AnnotationConfigApplicationContext();
        contexto.getEnvironment().getPropertySources().addFirst(new MapPropertySource("pruebas",
            Map.of("servicios.prestamos.reintento-espera-ms", "10")));
        contexto.register(ResilienciaConfig.class);
        contexto.registerBean(CirculacionRemota.class, () -> new CirculacionRemota(CirculacionClientConfig.crear(
            servidor.url(), Duration.ofSeconds(1), Duration.ofMillis(300), "token")));
        contexto.refresh();
        circulacion = contexto.getBean(CirculacionRemota.class);
    }

    @AfterAll
    static void parar() {
        contexto.close();
        servidor.close();
    }

    private static void primeroYDespues(Respuesta primera, Respuesta resto) {
        AtomicInteger llamadas = new AtomicInteger();
        servidor.responder(p -> llamadas.getAndIncrement() == 0 ? primera : resto);
    }

    private static final String ESTADO = "{\"ejemplarId\":5,\"libroId\":2,\"activo\":true,\"estado\":\"DISPONIBLE\",\"version\":1}";

    @Test
    void timeoutY503SeRepitenUnaVez() {
        primeroYDespues(Respuesta.lenta(1500), Respuesta.json(ESTADO));
        assertNotNull(circulacion.actualizarEjemplar(5, 2, true, "DISPONIBLE", "C-5"));
        assertEquals(2, servidor.recibidas().size());
        assertEquals(servidor.recibidas().get(0).cuerpo(), servidor.recibidas().get(1).cuerpo(), "misma petición idempotente");

        primeroYDespues(Respuesta.estado(503), Respuesta.json("{\"ejemplares\":2}"));
        circulacion.retirarLibro(2);
        assertEquals(2, servidor.recibidas().size());
    }

    @Test
    void unFalloPersistenteAcabaEnServicioNoDisponibleTrasDosIntentos() {
        servidor.responder(p -> Respuesta.estado(503));
        var error = assertThrows(ServicioNoDisponibleException.class, () -> circulacion.retirarLibro(2));
        assertEquals("préstamos", error.getServicio());
        assertEquals(2, servidor.recibidas().size());
    }

    @Test
    void elConflictoYOtrosErroresNoSeRepiten() {
        servidor.responder(p -> Respuesta.estado(409));
        assertThrows(EjemplarConPrestamoActivoException.class,
            () -> circulacion.actualizarEjemplar(5, 2, false, "DISPONIBLE", "C-5"));
        assertEquals(1, servidor.recibidas().size());

        for (int estado : new int[]{400, 401, 500}) {
            servidor.responder(p -> Respuesta.estado(estado));
            assertThrows(ServicioNoDisponibleException.class,
                () -> circulacion.actualizarEjemplar(5, 2, true, "DISPONIBLE", "C-5"));
            assertEquals(1, servidor.recibidas().size(), "HTTP " + estado);
        }
    }
}
