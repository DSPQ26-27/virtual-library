package com.biblioteca.gateway;

import java.net.URI;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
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
 *   <li>{@code GET /api/health}: respuesta del propio gateway, sin depender de los servicios.</li>
 *   <li>{@code /api/auth/**} y {@code /api/usuarios/**}: servicio de Usuarios.</li>
 *   <li>{@code /api/libros/**} (incluye categorías y ejemplares) y {@code /api/materias/**}: servicio de
 *       Catálogo.</li>
 *   <li>{@code /api/importaciones/**}: servicio de Importación.</li>
 *   <li>{@code /api/prestamos/**}, {@code /api/espera/**}, {@code /v3/api-docs/**} y Swagger UI:
 *       servicio de Préstamos.</li>
 *   <li>Cualquier otra ruta de {@code /api/**}: 404 del propio gateway (ya no hay un destino por defecto).</li>
 * </ol>
 * El proxy reenvía cabeceras y cookies sin tocarlas ({@code Cookie}, {@code Set-Cookie},
 * {@code X-CSRF-TOKEN}), así que la cookie XSRF-TOKEN que crea Usuarios sirve también para las
 * peticiones que van a Catálogo, Préstamos e Importación: todos validan el token CSRF de forma stateless.
 */
@Configuration(proxyBeanMethods = false)
class RutasGateway {

    static final RequestPredicate INTERNA = path("/internal").or(path("/internal/**"));

    @Bean
    RouterFunction<ServerResponse> rutas(
            @Value("${servicios.usuarios.url:http://localhost:8081}") URI usuarios,
            @Value("${servicios.catalogo.url:http://localhost:8082}") URI catalogo,
            @Value("${servicios.importacion.url:http://localhost:8084}") URI importacion,
            @Value("${servicios.prestamos.url:http://localhost:8083}") URI prestamos) {
        return route("api-interna-bloqueada")
                .route(INTERNA, RutasGateway::noEncontrada)
                .build()
            .and(route("salud-gateway")
                .route(GET("/api/health"), peticion -> ServerResponse.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("estado", "UP", "servicio", "gateway")))
                .build())
            .and(route("usuarios")
                .route(path("/api/auth/**").or(path("/api/usuarios/**")), http())
                .before(uri(usuarios))
                .build())
            .and(route("catalogo")
                .route(path("/api/libros").or(path("/api/libros/**"))
                    .or(path("/api/materias")).or(path("/api/materias/**")), http())
                .before(uri(catalogo))
                .build())
            .and(route("importacion")
                .route(path("/api/importaciones").or(path("/api/importaciones/**")), http())
                .before(uri(importacion))
                .build())
            .and(route("prestamos")
                .route(path("/api/prestamos").or(path("/api/prestamos/**"))
                    .or(path("/api/espera")).or(path("/api/espera/**"))
                    .or(path("/v3/api-docs/**")).or(path("/v3/api-docs"))
                    .or(path("/swagger-ui/**")).or(path("/swagger-ui.html")), http())
                .before(uri(prestamos))
                .build())
            .and(route("api-desconocida")
                .route(path("/api/**"), RutasGateway::noEncontrada)
                .build());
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
