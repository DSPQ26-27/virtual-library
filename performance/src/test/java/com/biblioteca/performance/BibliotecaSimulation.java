package com.biblioteca.performance;

import io.gatling.javaapi.core.Assertion;
import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.Simulation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;
import static com.biblioteca.performance.Recorridos.*;

/** Smoke y visitas de estudiantes; los datos se preparan antes de iniciar Gatling. */
public class BibliotecaSimulation extends Simulation {
    private final String url = EntornoSeguro.destino();
    private final String modo = System.getenv().getOrDefault("BIBLIOTECA_PERF_MODO", "Smoke");
    private final int usuarios = entero("BIBLIOTECA_PERF_USUARIOS", 10, 1, 50);
    private final int duracion = entero("BIBLIOTECA_PERF_DURACION", 300, 30, 1800);
    private final int calentamiento = modo.equals("Smoke") ? 0 : 60;
    private final DatosPrueba datos = new DatosPrueba(Path.of("target/casos.json"), EntornoSeguro.credencial("BIBLIOTECA_PERF_PROJECT"));
    private final AtomicInteger visitasMedidas = new AtomicInteger();
    private final AtomicInteger visitasTerminadas = new AtomicInteger();
    private volatile long inicio;
    private volatile boolean smokeTerminado;

    public BibliotecaSimulation() {
        var protocolo = http.baseUrl(url).acceptHeader("application/json")
            .contentTypeHeader("application/json").disableFollowRedirect();

        if (modo.equals("Smoke")) {
            setUp(scenario("Smoke de cinco procesos").exec(smoke()).injectOpen(atOnceUsers(1)))
                .protocols(protocolo).maxDuration(180)
                .assertions(global().failedRequests().count().is(0L), global().allRequests().count().is(24L));
            return;
        }
        if (!modo.equals("Carga")) throw new IllegalArgumentException("Modo desconocido.");

        // Una visita autentica una sola vez; la siguiente visita puede usar otra cuenta libre.
        var visita = scenario("Visitas de estudiantes")
            .exec(s -> {
                var cuenta = datos.tomar();
                if (cuenta == null) return s.markAsFailed();
                String fase = System.nanoTime() - inicio < Duration.ofSeconds(calentamiento).toNanos()
                    ? "Calentamiento" : "Medicion";
                if (fase.equals("Medicion")) visitasMedidas.incrementAndGet();
                return s.setAll(cuenta).set("cuenta", cuenta).set("fase", fase)
                    .set("libroReservaId", cuenta.get("libroEsperaId"));
            })
            .doIf(s -> s.contains("cuenta")).then(
                exitBlockOnFail().on(group("#{fase}").on(
                    entrar(), pause(2, 8),
                    actividad(), salir())))

            .exec(s -> {
                if (s.contains("cuenta")) {
                    datos.devolver(s.get("cuenta"), s.isFailed());
                    if (s.getString("fase").equals("Medicion")) visitasTerminadas.incrementAndGet();
                }
                return s;
            });

        var poblacion = visita.injectClosed(constantConcurrentUsers(usuarios).during(calentamiento + duracion));
        var criterios = new ArrayList<Assertion>();
        // Incluye fallos de CSRF, logout o mantenimiento que aborten una visita.
        criterios.add(details("Medicion").failedRequests().percent().lt(1.0));
        for (String operacion : new String[]{"Login", "Buscar", "Detalle", "Prestar", "Devolver", "Renovar", "Mis prestamos", "Espera"}) {
            criterios.add(details("Medicion", operacion).allRequests().count().gt(0L));
            criterios.add(details("Medicion", operacion).responseTime().percentile(95.0).lt(500));
            criterios.add(details("Medicion", operacion).responseTime().percentile(99.0).lt(1000));
            criterios.add(details("Medicion", operacion).failedRequests().percent().lt(1.0));
        }
        setUp(poblacion).protocols(protocolo).maxDuration(calentamiento + duracion + 120)
            .assertions(criterios.toArray(Assertion[]::new));
    }

    @Override public void before() { inicio = System.nanoTime(); Inicio127.marcar(); }
    @Override public void after() { guardarEstado(); }

    private ChainBuilder smoke() {
        Map<String, Object> primero = datos.estudiante(401);
        Map<String, Object> segundo = datos.estudiante(402);
        return exec(s -> s.setAll(primero).set("libroSmokeId", primero.get("libroId")))
            .exitBlockOnFail().on(group("Smoke").on(
                entrar(), buscar(), detalle(), prestar("Prestar"), pause(1), salir(),
                exec(s -> s.setAll(segundo).set("libroReservaId", s.getString("libroSmokeId"))),
                entrar(), esperar(), salir(), exec(s -> s.setAll(primero)), entrar(),
                devolver("Devolver"), salir(),
                exec(s -> s.setAll(segundo).set("libroId", s.getString("libroSmokeId"))), entrar(),
                exec(http("Comprobar asignacion").get("/api/espera/mias")
                    .check(status().is(200), jsonPath("$[0].id").is(s -> s.getString("solicitudId")),
                        jsonPath("$[0].estado").is("ASIGNADA"))),
                exec(http("Comprobar prestamo asignado").get("/api/prestamos/mios")
                    .check(status().is(200), jsonPath("$.activos[0].libroId").is(s -> s.getString("libroId")),
                        jsonPath("$.activos[0].estado").is("ACTIVO"), jsonPath("$.activos[0].id").saveAs("prestamoId"))),
                devolver("Devolver"), salir()))
            .exec(s -> { smokeTerminado = !s.isFailed(); return s; });
    }

    private void guardarEstado() {
        try {
            String json = "{\"datosAgotados\":%d,\"enUso\":%d,\"cuarentena\":%d,\"visitasMedidas\":%d,\"visitasTerminadas\":%d,\"smokeTerminado\":%s}"
                .formatted(datos.agotadas.get(), datos.enUso.get(), datos.cuarentena.get(), visitasMedidas.get(), visitasTerminadas.get(), smokeTerminado);
            Files.writeString(Path.of("target/estado-ejecucion.json"), json);
        } catch (Exception e) { throw new IllegalStateException("No se pudo guardar el estado de la ejecucion.", e); }
    }

    private static int entero(String nombre, int defecto, int minimo, int maximo) {
        int valor = Integer.parseInt(System.getenv().getOrDefault(nombre, Integer.toString(defecto)));
        if (valor < minimo || valor > maximo) throw new IllegalArgumentException("Valor fuera de rango: " + nombre);
        return valor;
    }
}
