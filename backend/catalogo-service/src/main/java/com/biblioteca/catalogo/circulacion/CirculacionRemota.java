package com.biblioteca.catalogo.circulacion;

import com.biblioteca.catalogo.EjemplarConPrestamoActivoException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/**
 * Llamadas a circulación dentro de la transacción de Catálogo (§4.5): un 409 se convierte en
 * {@link EjemplarConPrestamoActivoException} y cualquier otro error (red, timeout, 5xx o respuesta
 * vacía) en {@link ServicioNoDisponibleException}. Las dos salen del método {@code @Transactional}
 * del servicio y revierten el cambio local.
 */
@Component
public class CirculacionRemota {

    static final String SERVICIO = "préstamos";

    private final CirculacionClient cliente;

    public CirculacionRemota(CirculacionClient cliente) {
        this.cliente = cliente;
    }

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

    public void retirarLibro(long libroId) {
        try {
            cliente.retirarLibro(libroId);
        } catch (RestClientException ex) {
            throw new ServicioNoDisponibleException(SERVICIO, ex);
        }
    }
}
