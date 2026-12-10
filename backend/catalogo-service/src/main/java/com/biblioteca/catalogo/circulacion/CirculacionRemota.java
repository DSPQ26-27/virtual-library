package com.biblioteca.catalogo.circulacion;

import com.biblioteca.catalogo.EjemplarConPrestamoActivoException;
import com.biblioteca.comun.http.FalloTransitorio;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/**
 * Llamadas a circulación dentro de la transacción de Catálogo (§4.5): un 409 se convierte en
 * {@link EjemplarConPrestamoActivoException} y cualquier otro error (red, timeout, 5xx o respuesta
 * vacía) en {@link ServicioNoDisponibleException}. Las dos salen del método {@code @Transactional}
 * del servicio y revierten el cambio local.
 *
 * <p>Reintentos (#105): las dos llamadas son PUT idempotentes (Préstamos acepta la misma petición
 * repetida), así que repiten una vez los fallos transitorios ({@link FalloTransitorio}); un 409 u otro 4xx
 * no se repite. Cada intento es una petición independiente: Préstamos toma y suelta su bloqueo en cada
 * una, nunca lo mantiene entre intentos.
 */
@Component
public class CirculacionRemota {

    static final String SERVICIO = "préstamos";

    private final CirculacionClient cliente;

    public CirculacionRemota(CirculacionClient cliente) {
        this.cliente = cliente;
    }

    /** Alta, baja o cambio de estado de una copia en Préstamos; devuelve su estado de circulación. */
    @Retryable(predicate = FalloTransitorio.class,
        maxRetriesString = "${servicios.prestamos.reintentos:1}",
        delayString = "${servicios.prestamos.reintento-espera-ms:200}",
        multiplierString = "${servicios.prestamos.reintento-multiplicador:2}")
    public EstadoCirculacion actualizarEjemplar(long ejemplarId, long libroId, boolean activo, String estado,
            String codigo) {
        try {
            EstadoCirculacion respuesta = cliente.actualizarEjemplar(ejemplarId,
                new DatosCirculacion(libroId, activo, estado, codigo));
            if (respuesta == null) throw new IllegalStateException("Respuesta vacía de circulación.");
            return respuesta;
        } catch (HttpClientErrorException.Conflict ex) {
            throw new EjemplarConPrestamoActivoException(activo
                ? "No se puede cambiar el estado de un ejemplar con un préstamo activo."
                : "No se puede retirar un ejemplar con un préstamo activo.");
        } catch (RestClientException | IllegalStateException ex) {
            throw new ServicioNoDisponibleException(SERVICIO, ex);
        }
    }

    /** Pide a Préstamos que deje de prestar todas las copias de un libro. */
    @Retryable(predicate = FalloTransitorio.class,
        maxRetriesString = "${servicios.prestamos.reintentos:1}",
        delayString = "${servicios.prestamos.reintento-espera-ms:200}",
        multiplierString = "${servicios.prestamos.reintento-multiplicador:2}")
    public void retirarLibro(long libroId) {
        try {
            cliente.retirarLibro(libroId);
        } catch (RestClientException ex) {
            throw new ServicioNoDisponibleException(SERVICIO, ex);
        }
    }
}
