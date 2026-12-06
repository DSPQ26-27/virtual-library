package com.biblioteca.importacion.catalogo;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * Servidor HTTP real (JDK) que hace de servicio de Préstamos (circulación) en las pruebas: responde lo que diga
 * {@link #responder}, puede tardar más que el timeout de lectura y guarda las peticiones recibidas.
 */
public class ServidorHttpFalso implements AutoCloseable {

    /** Respuesta para una petición: estado HTTP, cuerpo JSON y retraso antes de contestar. */
    public record Respuesta(int estado, String cuerpo, long retrasoMs) {
        public static Respuesta json(String cuerpo) { return new Respuesta(200, cuerpo, 0); }
        public static Respuesta estado(int estado) { return new Respuesta(estado, "{}", 0); }
        public static Respuesta lenta(long ms) { return new Respuesta(200, "{}", ms); }
    }

    /** Petición recibida: método, ruta, cabecera X-Internal-Token y cuerpo. */
    public record Peticion(String metodo, String ruta, String token, String cuerpo) {}

    @FunctionalInterface
    public interface Responder {
        Respuesta responder(Peticion peticion);
    }

    private final HttpServer servidor;
    private final List<Peticion> recibidas = new CopyOnWriteArrayList<>();
    private volatile Responder responder = p -> Respuesta.estado(500);

    public ServidorHttpFalso() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.setExecutor(Executors.newCachedThreadPool());
        servidor.createContext("/", this::atender);
        servidor.start();
    }

    public String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    public void responder(Responder nuevo) {
        responder = nuevo;
        recibidas.clear();
    }

    public List<Peticion> recibidas() {
        return List.copyOf(recibidas);
    }

    private void atender(HttpExchange intercambio) throws IOException {
        try (intercambio) {
            String cuerpo = new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Peticion peticion = new Peticion(intercambio.getRequestMethod(), intercambio.getRequestURI().getPath(),
                intercambio.getRequestHeaders().getFirst("X-Internal-Token"), cuerpo);
            recibidas.add(peticion);
            Respuesta respuesta = responder.responder(peticion);
            if (respuesta.retrasoMs() > 0) {
                Thread.sleep(respuesta.retrasoMs());
            }
            byte[] bytes = respuesta.cuerpo().getBytes(StandardCharsets.UTF_8);
            intercambio.getResponseHeaders().add("Content-Type", "application/json");
            intercambio.sendResponseHeaders(respuesta.estado(), bytes.length);
            intercambio.getResponseBody().write(bytes);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ex) {
            // El cliente cerró la conexión por timeout: es lo que se prueba.
        }
    }

    @Override
    public void close() {
        servidor.stop(0);
    }
}
