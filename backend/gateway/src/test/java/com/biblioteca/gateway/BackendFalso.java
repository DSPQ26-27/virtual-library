package com.biblioteca.gateway;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Servicio de destino simulado: registra lo que recibe y responde identificándose. */
final class BackendFalso implements AutoCloseable {

    record Recibida(String metodo, String ruta, Map<String, List<String>> cabeceras, String cuerpo) {
        String cabecera(String nombre) {
            return cabeceras.entrySet().stream()
                .filter(e -> e.getKey() != null && e.getKey().equalsIgnoreCase(nombre))
                .map(e -> String.join(",", e.getValue())).findFirst().orElse(null);
        }
    }

    private final HttpServer servidor;
    private final List<Recibida> recibidas = new CopyOnWriteArrayList<>();

    BackendFalso(String nombre) throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/", intercambio -> {
            String cuerpo = new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String uri = intercambio.getRequestURI().getRawPath()
                + (intercambio.getRequestURI().getRawQuery() == null ? "" : "?" + intercambio.getRequestURI().getRawQuery());
            recibidas.add(new Recibida(intercambio.getRequestMethod(), uri,
                Map.copyOf(intercambio.getRequestHeaders()), cuerpo));
            byte[] respuesta = ("{\"servicio\":\"" + nombre + "\",\"ruta\":\"" + uri + "\"}")
                .getBytes(StandardCharsets.UTF_8);
            intercambio.getResponseHeaders().add("Content-Type", "application/json");
            intercambio.getResponseHeaders().add("Set-Cookie", "XSRF-TOKEN=abc123; Path=/; SameSite=Lax");
            intercambio.getResponseHeaders().add("Set-Cookie", "BIBLIOTECA_TOKEN=jwt; Path=/; HttpOnly");
            intercambio.sendResponseHeaders(nombre.equals("prestamos") && uri.startsWith("/api/prestamos/no-existe") ? 404 : 200,
                respuesta.length);
            intercambio.getResponseBody().write(respuesta);
            intercambio.close();
        });
        servidor.start();
    }

    String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    List<Recibida> recibidas() {
        return recibidas;
    }

    void limpiar() {
        recibidas.clear();
    }

    @Override
    public void close() {
        servidor.stop(0);
    }
}
