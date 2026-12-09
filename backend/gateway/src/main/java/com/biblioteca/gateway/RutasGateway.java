package com.biblioteca.gateway;

import java.io.IOException;
import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.servlet.function.RequestPredicate;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;
import static org.springframework.web.servlet.function.RequestPredicates.GET;
import static org.springframework.web.servlet.function.RequestPredicates.path;

/**
 * Tabla de rutas del gateway, en orden de prioridad:
 * <ol>
 *   <li>{@code /internal/**}: nunca se expone hacia fuera (404). La API interna solo se usa entre
 *       servicios dentro de la red de Docker, protegida además con {@code X-Internal-Token}.</li>
 *   <li>{@code GET /api/health}: responde el propio gateway (siempre 200) con el estado de cada servicio
 *       (ver {@link SaludServicios}).</li>
 *   <li>{@code /api/auth/**} y {@code /api/usuarios/**}: servicio de Usuarios.</li>
 *   <li>{@code /api/libros/**} (incluye categorías y ejemplares) y {@code /api/materias/**}: servicio de
 *       Catálogo.</li>
 *   <li>{@code /api/importaciones/**}: servicio de Importación.</li>
 *   <li>{@code /api/prestamos/**}, {@code /api/espera/**}, {@code /api/avisos/**}, {@code /api/admin/configuracion-prestamos}
 *       (US18), {@code /v3/api-docs/**} y Swagger UI: servicio de Préstamos.</li>
 *   <li>Cualquier otra ruta de {@code /api/**}: 404 del propio gateway (ya no hay un destino por defecto).</li>
 * </ol>
 * El proxy reenvía cabeceras y cookies sin tocarlas ({@code Cookie}, {@code Set-Cookie},
 * {@code X-CSRF-TOKEN}), así que la cookie XSRF-TOKEN que crea Usuarios sirve también para las
 * peticiones que van a Catálogo, Préstamos e Importación: todos validan el token CSRF de forma stateless.
 *
 * <p>Fallos de comunicación (#105): las respuestas del servicio, también 4xx y 5xx, se devuelven tal cual.
 * Solo un fallo de transporte (conexión rechazada, nombre desconocido, conexión cortada o tiempo de
 * espera agotado, ver {@code spring.http.clients.*}) se convierte en un 503 {@code SERVICIO_NO_DISPONIBLE}
 * con el nombre del servicio. El gateway no reintenta: no sabe si la petición (un préstamo, una
 * devolución) llegó a ejecutarse, y repetirla podría duplicarla.
 */
@Configuration(proxyBeanMethods = false)
class RutasGateway {

    static final RequestPredicate INTERNA = path("/internal").or(path("/internal/**"));
    static final String SERVICIO_NO_DISPONIBLE = "SERVICIO_NO_DISPONIBLE";

    @Bean
    RouterFunction<ServerResponse> rutas(
            @Value("${servicios.usuarios.url:http://localhost:8081}") URI usuarios,
            @Value("${servicios.catalogo.url:http://localhost:8082}") URI catalogo,
            @Value("${servicios.importacion.url:http://localhost:8084}") URI importacion,
            @Value("${servicios.prestamos.url:http://localhost:8083}") URI prestamos,
            SaludServicios salud) {
        return route("api-interna-bloqueada")
                .route(INTERNA, RutasGateway::noEncontrada)
                .build()
            .and(route("salud-gateway")
                .route(GET("/api/health"), peticion -> ServerResponse.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(salud.comprobar()))
                .build())
            .and(proxy("usuarios", path("/api/auth/**").or(path("/api/usuarios/**")), usuarios))
            .and(proxy("catalogo", path("/api/libros").or(path("/api/libros/**"))
                .or(path("/api/materias")).or(path("/api/materias/**")), catalogo))
            .and(proxy("importacion", path("/api/importaciones").or(path("/api/importaciones/**")), importacion))
            .and(proxy("prestamos", path("/api/prestamos").or(path("/api/prestamos/**"))
                .or(path("/api/espera")).or(path("/api/espera/**"))
                .or(path("/api/avisos")).or(path("/api/avisos/**"))
                .or(path("/api/admin/configuracion-prestamos"))
                .or(path("/v3/api-docs/**")).or(path("/v3/api-docs"))
                .or(path("/swagger-ui/**")).or(path("/swagger-ui.html")), prestamos))
            .and(route("api-desconocida")
                .route(path("/api/**"), RutasGateway::noEncontrada)
                .build());
    }

    /** Ruta hacia un servicio: si no se puede hablar con él, 503 con su nombre en vez de un 500. */
    private static RouterFunction<ServerResponse> proxy(String servicio, RequestPredicate rutas, URI destino) {
        return route(servicio)
            .route(rutas, http())
            .before(uri(destino))
            .onError(RutasGateway::esFalloDeTransporte, (error, peticion) -> noDisponible(servicio, peticion))
            .build();
    }

    /** Conexión rechazada, host desconocido, conexión cortada o timeout: cualquier E/S en la cadena de causas. */
    static boolean esFalloDeTransporte(Throwable error) {
        for (Throwable causa = error; causa != null; causa = causa.getCause()) {
            if (causa instanceof ResourceAccessException || causa instanceof IOException) {
                return true;
            }
            if (causa.getCause() == causa) {
                break;
            }
        }
        return false;
    }

    static ServerResponse noDisponible(String servicio, ServerRequest peticion) {
        String detalle = "El servicio de " + nombreVisible(servicio)
            + " no está disponible. Inténtalo de nuevo en unos minutos.";
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, detalle);
        problema.setTitle("Servicio no disponible");
        problema.setInstance(URI.create(peticion.path()));
        problema.setProperty("codigo", SERVICIO_NO_DISPONIBLE);
        problema.setProperty("servicio", servicio);
        problema.setProperty("message", detalle);
        return ServerResponse.status(HttpStatus.SERVICE_UNAVAILABLE)
            .header("Retry-After", "5")
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problema);
    }

    private static String nombreVisible(String servicio) {
        return switch (servicio) {
            case "usuarios" -> "usuarios";
            case "catalogo" -> "catálogo";
            case "importacion" -> "importación";
            case "prestamos" -> "préstamos";
            default -> servicio;
        };
    }

    private static ServerResponse noEncontrada(ServerRequest peticion) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,
            "El recurso solicitado no existe.");
        problema.setTitle("No encontrado");
        problema.setProperty("codigo", "NO_ENCONTRADO");
        problema.setInstance(URI.create(peticion.path()));
        return ServerResponse.status(HttpStatus.NOT_FOUND)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problema);
    }
}
