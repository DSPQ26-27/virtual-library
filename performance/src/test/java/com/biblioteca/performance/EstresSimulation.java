package com.biblioteca.performance;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.core.OpenInjectionStep;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;
import static com.biblioteca.performance.Recorridos.*;

/** Una sola base; entra un estudiante cada segundo y los anteriores siguen operando. */
public class EstresSimulation extends Simulation {
    private final String url=EntornoSeguro.destino();
    private final DatosPrueba datos=new DatosPrueba(Path.of("target/casos.json"),EntornoSeguro.credencial("BIBLIOTECA_PERF_PROJECT"),ControlEstres.CUENTAS_PREPARADAS);
    private final int duracionMaxima=Integer.parseInt(System.getenv().getOrDefault("BIBLIOTECA_PERF_DURACION","1800"));
    private final ControlEstres control=new ControlEstres(duracionMaxima);
    private final AtomicInteger vueltas=new AtomicInteger(), terminadas=new AtomicInteger();

    public EstresSimulation() {
        Recorridos.control=control;
        var estudiante=scenario("Estudiantes persistentes")
            .exec(s -> {
                if (!control.admitir()) return s;
                var cuenta=datos.tomar();
                if (cuenta==null) { control.datosAgotados(); control.salir(); return s.markAsFailed(); }
                return s.setAll(cuenta).set("cuenta",cuenta).set("libroReservaId",cuenta.get("libroEsperaId"));
            })
            .doIf(s -> s.contains("cuenta")).then(
                entrar(), exec(s -> s.set("autenticado",!s.isFailed()).set("inicioSesion",System.nanoTime())),
                asLongAs(s -> control.continuar() && !s.isFailed(), "vuelta", false).on(
                    exec(s -> { boolean medida=control.fase().startsWith("Intervalo-"); if (medida) vueltas.incrementAndGet(); return s.set("vueltaMedida",medida); }),
                    // La sesion real caduca a los 30 min: renovar login y CSRF antes de que ocurra.
                    doIf(s -> renovarSesion(System.nanoTime()-s.getLong("inicioSesion"))).then(
                        entrar(), exec(s -> s.set("inicioSesion",System.nanoTime()))),
                    pause(2,8), actividad(),
                    exec(s -> { if (s.getBoolean("vueltaMedida")) terminadas.incrementAndGet(); return s; })),
                // Un fallo puede dejar una escritura incierta: retirar esa cuenta, sin repetirla.
                exec(s -> s.set("falloCuenta",s.isFailed()).markAsSucceeded()),
                doIf(s -> s.getBoolean("autenticado") && s.contains("csrf")).then(salir()),
                exec(s -> {
                    Map<String,Object> cuenta=s.get("cuenta");
                    datos.devolver(cuenta,s.getBoolean("falloCuenta") || s.isFailed()); control.salir();
                    return s;
                }));

        // Este usuario no hace HTTP. Para la inyeccion al detectar degradacion, tras dejar terminar las operaciones.
        var supervisor=scenario("Supervision sin HTTP")
            .asLongAs(s -> control.continuar()).on(exec(s -> { control.revisar(); return s; }),pause(1))
            .asLongAs(s -> control.activos()>0).on(pause(1))
            .exec(stopLoadGenerator("Fin del estres progresivo; consultar estres.json."));
        setUp(estudiante.injectOpen(llegadaContinua(control.duracionTotal())),supervisor.injectOpen(atOnceUsers(1)))
            .protocols(http.baseUrl(url).acceptHeader("application/json").contentTypeHeader("application/json").disableFollowRedirect())
            .maxDuration(control.duracionTotal()+120)
            .assertions(global().allRequests().count().gt(0L));
    }

    static boolean renovarSesion(long tiempoTranscurrido) { return tiempoTranscurrido>=Duration.ofMinutes(25).toNanos(); }

    static OpenInjectionStep llegadaContinua(int segundos) { return constantUsersPerSec(ControlEstres.USUARIOS_POR_SEGUNDO).during(segundos); }

    @Override public void before() { control.iniciar(); }
    @Override public void after() {
        try {
            var json=new ObjectMapper();
            json.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/estres.json").toFile(),control.resumen());
            json.writeValue(Path.of("target/estado-ejecucion.json").toFile(),Map.of(
                "datosAgotados",datos.agotadas.get(),"enUso",datos.enUso.get(),"cuarentena",datos.cuarentena.get(),
                "visitasMedidas",vueltas.get(),"visitasTerminadas",terminadas.get(),"smokeTerminado",false));
        } catch (Exception e) { throw new IllegalStateException("No se pudo guardar el resultado del estres.",e); }
    }
}
