package com.biblioteca.gateway;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Estado de cada servicio para {@code GET /api/health} (#105). Consulta en paralelo el
 * {@code /actuator/health} de cada uno con un tiempo máximo corto y nunca falla: el gateway responde
 * 200 aunque algún servicio esté caído, con {@code "estado": "DEGRADADO"} y el servicio en {@code DOWN}.
 */
@Component
class SaludServicios implements DisposableBean {

    private final Map<String, URI> servicios = new LinkedHashMap<>();
    private final Duration timeout;
    private final ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor();
    private final HttpClient cliente;

    SaludServicios(@Value("${servicios.usuarios.url:http://localhost:8081}") URI usuarios,
                   @Value("${servicios.catalogo.url:http://localhost:8082}") URI catalogo,
                   @Value("${servicios.prestamos.url:http://localhost:8083}") URI prestamos,
                   @Value("${servicios.importacion.url:http://localhost:8084}") URI importacion,
                   @Value("${gateway.salud.timeout:1s}") Duration timeout) {
        servicios.put("usuarios", usuarios.resolve("/actuator/health"));
        servicios.put("catalogo", catalogo.resolve("/actuator/health"));
        servicios.put("prestamos", prestamos.resolve("/actuator/health"));
        servicios.put("importacion", importacion.resolve("/actuator/health"));
        this.timeout = timeout;
        this.cliente = HttpClient.newBuilder().connectTimeout(timeout).executor(hilos).build();
    }

    Map<String, Object> comprobar() {
        Map<String, CompletableFuture<String>> pendientes = new LinkedHashMap<>();
        // Límite total por servicio: el timeout del cliente no cubre la resolución DNS de un nombre que no existe.
        long limite = timeout.toMillis() + 250;
        servicios.forEach((nombre, url) -> pendientes.put(nombre, CompletableFuture.supplyAsync(() -> estado(url), hilos)
            .completeOnTimeout("DOWN", limite, TimeUnit.MILLISECONDS)));
        Map<String, String> estados = new LinkedHashMap<>();
        pendientes.forEach((nombre, futuro) -> estados.put(nombre, futuro.join()));
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("estado", estados.values().stream().allMatch("UP"::equals) ? "UP" : "DEGRADADO");
        cuerpo.put("servicio", "gateway");
        cuerpo.put("servicios", estados);
        return cuerpo;
    }

    private String estado(URI url) {
        try {
            HttpResponse<Void> respuesta = cliente.send(HttpRequest.newBuilder(url).timeout(timeout).GET().build(),
                HttpResponse.BodyHandlers.discarding());
            return respuesta.statusCode() == 200 ? "UP" : "DOWN";
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return "DOWN";
        } catch (Exception ex) {
            return "DOWN";
        }
    }

    /** Al parar el gateway, cierra el cliente y los hilos de las consultas de salud. */
    @Override
    public void destroy() {
        cliente.shutdownNow();
        hilos.shutdownNow();
    }
}
