package com.biblioteca.importacion.catalogo;

import java.util.Map;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/** API interna de importación de Catálogo (cabecera X-Internal-Token, ver CatalogoClientConfig). */
@HttpExchange("/internal/importacion")
public interface CatalogoClient {

    /** Upsert idempotente de un lote por ISBN / clave de Open Library. */
    @PostExchange("/lotes")
    ResultadoLote importarLote(@RequestBody LoteImportacion lote);

    /** {"libros": n}: libros que tiene ya el catálogo. */
    @GetExchange("/recuento")
    Map<String, Long> recuento();

    /** {"ejemplares": n}: alta en circulación de los ejemplares de Catálogo (solo libros con copias). */
    @PostExchange("/sincronizacion")
    Map<String, Integer> sincronizarCirculacion();
}
