package com.biblioteca.comun.http;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FalloTransitorioUnitTests {

    private final FalloTransitorio predicado = new FalloTransitorio();

    private static HttpServerErrorException servidor(HttpStatus estado) {
        return HttpServerErrorException.create(estado, estado.getReasonPhrase(), HttpHeaders.EMPTY, new byte[0],
            StandardCharsets.UTF_8);
    }

    @Test
    void reintentaFallosDeTransporteAunqueVenganEnvueltos() {
        ResourceAccessException red = new ResourceAccessException("rechazada", new ConnectException("x"));
        assertTrue(predicado.shouldRetry(null, red));
        assertTrue(predicado.shouldRetry(null, new IllegalStateException("envuelta", red)));
    }

    @Test
    void reintentaSolo502503Y504() {
        assertTrue(FalloTransitorio.esTransitorio(servidor(HttpStatus.BAD_GATEWAY)));
        assertTrue(FalloTransitorio.esTransitorio(servidor(HttpStatus.SERVICE_UNAVAILABLE)));
        assertTrue(FalloTransitorio.esTransitorio(new RuntimeException(servidor(HttpStatus.GATEWAY_TIMEOUT))));
        assertFalse(FalloTransitorio.esTransitorio(servidor(HttpStatus.INTERNAL_SERVER_ERROR)));
    }

    @Test
    void nuncaReintentaErroresDelCliente() {
        for (HttpStatus estado : new HttpStatus[]{HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND,
                HttpStatus.CONFLICT}) {
            assertFalse(FalloTransitorio.esTransitorio(HttpClientErrorException.create(estado, "", HttpHeaders.EMPTY,
                new byte[0], StandardCharsets.UTF_8)), estado.toString());
        }
        assertFalse(FalloTransitorio.esTransitorio(new IllegalStateException("respuesta vacía")));
        assertFalse(FalloTransitorio.esTransitorio(null));
    }
}
