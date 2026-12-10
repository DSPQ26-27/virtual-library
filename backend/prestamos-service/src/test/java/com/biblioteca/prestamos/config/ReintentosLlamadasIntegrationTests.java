package com.biblioteca.prestamos.config;

import com.biblioteca.prestamos.catalogo.AvisoEstado;
import com.biblioteca.prestamos.catalogo.CatalogoClientConfig;
import com.biblioteca.prestamos.catalogo.CatalogoRemoto;
import com.biblioteca.prestamos.usuarios.EstadoUsuario;
import com.biblioteca.prestamos.usuarios.IdsRequest;
import com.biblioteca.prestamos.usuarios.ServicioNoDisponibleException;
import com.biblioteca.prestamos.usuarios.UsuariosClient;
import com.biblioteca.prestamos.usuarios.UsuariosClientConfig;
import com.biblioteca.prestamos.usuarios.UsuariosFalsoHttp;
import com.biblioteca.prestamos.usuarios.UsuariosFalsoHttp.Respuesta;
import com.biblioteca.prestamos.usuarios.UsuariosRemotos;
import com.biblioteca.prestamos.usuarios.UsuarioResumen;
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

/**
 * Reintentos de las llamadas de Préstamos (#105) con los beans reales (proxy de {@code @Retryable}) contra
 * un servidor HTTP de verdad: solo se repiten las lecturas hechas sin el bloqueo de coordinación y solo
 * ante fallos transitorios (red, timeout, 502/503/504).
 */
class ReintentosLlamadasIntegrationTests {

    static UsuariosFalsoHttp servidor;
    static AnnotationConfigApplicationContext contexto;
    static UsuariosRemotos usuarios;
    static CatalogoRemoto catalogo;

    @BeforeAll
    static void arrancar() throws Exception {
        servidor = new UsuariosFalsoHttp();
        contexto = new AnnotationConfigApplicationContext();
        contexto.getEnvironment().getPropertySources().addFirst(new MapPropertySource("pruebas", Map.of(
            "servicios.usuarios.reintento-espera-ms", "10",
            "servicios.catalogo.reintento-espera-ms", "10")));
        contexto.register(ResilienciaConfig.class);
        contexto.registerBean(UsuariosRemotos.class, () -> new UsuariosRemotos(UsuariosClientConfig.crear(
            servidor.url(), Duration.ofSeconds(1), Duration.ofMillis(300), "token")));
        contexto.registerBean(CatalogoRemoto.class, () -> new CatalogoRemoto(CatalogoClientConfig.crear(
            servidor.url(), Duration.ofSeconds(1), Duration.ofMillis(300), "token")));
        contexto.refresh();
        usuarios = contexto.getBean(UsuariosRemotos.class);
        catalogo = contexto.getBean(CatalogoRemoto.class);
    }

    @AfterAll
    static void parar() {
        contexto.close();
        servidor.close();
    }

    /** Primero responde {@code primera}; después, {@code resto}. */
    private static void primeroYDespues(Respuesta primera, Respuesta resto) {
        AtomicInteger llamadas = new AtomicInteger();
        servidor.responder(p -> llamadas.getAndIncrement() == 0 ? primera : resto);
    }

    @Test
    void unTimeoutSeRepiteUnaVezYLaSegundaLlamadaFunciona() {
        primeroYDespues(Respuesta.lenta(1500), Respuesta.json("{\"id\":7,\"activo\":true,\"rol\":\"STUDENT\"}"));

        assertTrue(usuarios.estado(7).orElseThrow().esEstudianteActivo());
        assertEquals(2, servidor.recibidas().size());
    }

    @Test
    void un503SeRepiteYUnFalloPersistenteAcabaEn503() {
        primeroYDespues(Respuesta.estado(503), Respuesta.json("{\"id\":7,\"activo\":true,\"rol\":\"STUDENT\"}"));
        assertTrue(usuarios.estado(7).isPresent());
        assertEquals(2, servidor.recibidas().size());

        servidor.responder(p -> Respuesta.estado(502));
        var error = assertThrows(ServicioNoDisponibleException.class, () -> usuarios.estado(7));
        assertEquals("usuarios", error.getServicio());
        assertEquals(2, servidor.recibidas().size(), "un intento y un reintento (servicios.usuarios.reintentos=1)");
    }

    @Test
    void losErroresDelClienteYLos500NoSeRepiten() {
        for (int estado : new int[]{400, 401, 403, 500}) {
            servidor.responder(p -> Respuesta.estado(estado));
            assertThrows(ServicioNoDisponibleException.class, () -> usuarios.estado(7));
            assertEquals(1, servidor.recibidas().size(), "HTTP " + estado);
        }
        servidor.responder(p -> Respuesta.estado(404));
        assertTrue(usuarios.estado(7).isEmpty());
        assertEquals(1, servidor.recibidas().size());
    }

    @Test
    void laConsultaDeLaColaFifoNoSeRepiteNuncaPorqueVaConElBloqueoTomado() {
        servidor.responder(p -> Respuesta.estado(503));
        assertThrows(ServicioNoDisponibleException.class, () -> usuarios.estados(List.of(1L, 2L)));
        assertEquals(1, servidor.recibidas().size());

        servidor.responder(p -> Respuesta.lenta(1500));
        assertThrows(ServicioNoDisponibleException.class, () -> usuarios.estados(List.of(1L)));
        assertEquals(1, servidor.recibidas().size());
    }

    @Test
    void elLibroSeRepiteYLosTitulosSeDegradanSinRepetir() {
        primeroYDespues(Respuesta.estado(504),
            Respuesta.json("{\"id\":3,\"titulo\":\"T\",\"autor\":\"A\",\"isbn\":null,\"retirado\":false}"));
        assertEquals("T", catalogo.libro(3).orElseThrow().titulo());
        assertEquals(2, servidor.recibidas().size());

        servidor.responder(p -> Respuesta.estado(503));
        var titulos = catalogo.titulos(List.of(3L));
        assertFalse(titulos.completos());
        assertEquals(1, servidor.recibidas().size());
    }

    @Test
    void elOutboxNoSeRepiteDentroDeLaLlamadaPorqueLoRepiteElPlanificador() {
        servidor.responder(p -> Respuesta.estado(503));
        assertThrows(ServicioNoDisponibleException.class,
            () -> catalogo.enviarEstados(List.of(new AvisoEstado(1, "PRESTADO", 2))));
        assertEquals(1, servidor.recibidas().size());
    }

    @Test
    void unServicioParadoSeRepiteUnaVezYAcabaEn503() throws Exception {
        UsuariosFalsoHttp parado = new UsuariosFalsoHttp();
        String url = parado.url();
        parado.close();
        try (var otro = new AnnotationConfigApplicationContext()) {
            otro.getEnvironment().getPropertySources().addFirst(new MapPropertySource("pruebas",
                Map.of("servicios.usuarios.reintento-espera-ms", "10")));
            otro.register(ResilienciaConfig.class);
            AtomicInteger intentos = new AtomicInteger();
            UsuariosClient real = UsuariosClientConfig.crear(url, Duration.ofMillis(300), Duration.ofMillis(300), "t");
            otro.registerBean(UsuariosRemotos.class, () -> new UsuariosRemotos(new UsuariosClient() {
                @Override
                public EstadoUsuario estado(long id) {
                    intentos.incrementAndGet();
                    return real.estado(id);
                }

                @Override
                public List<EstadoUsuario> estados(IdsRequest ids) {
                    return real.estados(ids);
                }

                @Override
                public List<UsuarioResumen> resumenes(IdsRequest ids) {
                    return real.resumenes(ids);
                }
            }));
            otro.refresh();
            var error = assertThrows(ServicioNoDisponibleException.class,
                () -> otro.getBean(UsuariosRemotos.class).estado(1));
            assertEquals("usuarios", error.getServicio());
            assertEquals(2, intentos.get());
        }
    }
}
