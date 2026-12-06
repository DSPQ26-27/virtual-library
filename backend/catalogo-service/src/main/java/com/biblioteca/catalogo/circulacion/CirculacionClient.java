package com.biblioteca.catalogo.circulacion;

import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PutExchange;

/**
 * API interna de circulación del servicio de Préstamos (hoy el monolito), con X-Internal-Token
 * (ver CirculacionClientConfig). Las dos llamadas son idempotentes.
 */
@HttpExchange("/internal")
public interface CirculacionClient {

    /** Alta, reactivación, retirada o estado manual de un ejemplar; 409 si tiene un préstamo activo. */
    @PutExchange("/ejemplares/{id}")
    EstadoCirculacion actualizarEjemplar(@PathVariable long id, @RequestBody DatosCirculacion datos);

    /** El libro deja de prestarse y de asignarse a la lista de espera en todas sus copias. */
    @PutExchange("/libros/{id}/retirada")
    Map<String, Integer> retirarLibro(@PathVariable long id);
}
