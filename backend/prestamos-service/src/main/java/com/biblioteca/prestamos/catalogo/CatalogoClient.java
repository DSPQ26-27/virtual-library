package com.biblioteca.prestamos.catalogo;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.annotation.PutExchange;

/** API interna del servicio de Catálogo (cabecera X-Internal-Token, ver CatalogoClientConfig). */
@HttpExchange("/internal")
public interface CatalogoClient {

    /** Resumen de un libro; 404 si no existe. */
    @GetExchange("/libros/{id}/resumen")
    LibroResumen resumen(@PathVariable long id);

    /** Resúmenes de varios libros en una sola llamada; los ids desconocidos no aparecen. */
    @PostExchange("/libros/resumen")
    List<LibroResumen> resumenes(@RequestBody IdsLibros ids);

    /** Lote de avisos del outbox; Catálogo solo aplica los de versión más nueva. */
    @PutExchange("/ejemplares/estado")
    Map<String, Integer> actualizarEstados(@RequestBody List<AvisoEstado> avisos);
}
