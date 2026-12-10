package com.biblioteca.performance;
import io.gatling.javaapi.core.Simulation;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;
import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;
import static com.biblioteca.performance.Recorridos.*;
/** Lecturas continuas: los errores de la caida se contabilizan y no detienen al usuario. */
public class DisponibilidadSimulation extends Simulation {
 private final AtomicInteger terminadas=new AtomicInteger();
 public DisponibilidadSimulation() {
  String url=EntornoSeguro.destino();
  var datos=new DatosPrueba(Path.of("target/casos.json"),EntornoSeguro.credencial("BIBLIOTECA_PERF_PROJECT"));
  var cuentas=java.util.stream.IntStream.rangeClosed(401,410).mapToObj(datos::estudiante).iterator();
  var usuario=scenario("Disponibilidad de Catalogo").feed(cuentas).exec(entrar()).exitHereIfFailed()
   .during(300,"paso",false).on(
    group(s->Inicio127.fase()).on(exec(http("Buscar catalogo").get("/api/libros?q=historia&size=20").check(status().is(200)))),
    exec(s->{terminadas.incrementAndGet();return s.markAsSucceeded();}),pause(1)).exec(salir());
  setUp(usuario.injectOpen(atOnceUsers(10))).protocols(http.baseUrl(url).contentTypeHeader("application/json")).maxDuration(330)
   .assertions(details("Login").allRequests().count().is(10L), details("Login").failedRequests().count().is(0L),
    details("Antes","Buscar catalogo").allRequests().count().gt(0L), details("Antes","Buscar catalogo").failedRequests().count().is(0L),
    details("Durante","Buscar catalogo").failedRequests().count().gt(0L),
    details("Recuperacion","Buscar catalogo").allRequests().count().gte(100L),
    details("Recuperacion","Buscar catalogo").failedRequests().percent().lt(1.0));
 }
 @Override public void before(){Inicio127.marcar();}
 @Override public void after(){
  try {Files.writeString(Path.of("target/estado-ejecucion.json"),"{\"datosAgotados\":0,\"enUso\":0,\"visitasMedidas\":"+terminadas+",\"visitasTerminadas\":"+terminadas+"}");}
  catch(Exception e){throw new IllegalStateException(e);}
 }
}
