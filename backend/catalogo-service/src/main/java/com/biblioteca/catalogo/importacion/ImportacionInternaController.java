package com.biblioteca.catalogo.importacion;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * API interna para el servicio de Importación (X-Internal-Token):
 * <ul>
 *   <li>{@code POST /internal/importacion/lotes} {libros:[...]}: upsert idempotente por ISBN / clave Open Library.</li>
 *   <li>{@code GET /internal/importacion/recuento}: {libros: n}, para el modo automático.</li>
 *   <li>{@code POST /internal/importacion/sincronizacion}: alta en circulación de los ejemplares existentes.</li>
 * </ul>
 * Los errores de datos (400 DATOS_NO_VALIDOS) los responde CatalogoInternoExceptionHandler y la caída de
 * circulación (503) ErroresServiciosHandler.
 */
@Hidden
@RestController
public class ImportacionInternaController {

    private final ImportacionLotesService lotes;
    private final SincronizacionCirculacionService sincronizacion;

    public ImportacionInternaController(ImportacionLotesService lotes, SincronizacionCirculacionService sincronizacion) {
        this.lotes = lotes;
        this.sincronizacion = sincronizacion;
    }

    /** {@code POST /internal/importacion/lotes}: guarda un lote de libros importados (idempotente). */
    @PostMapping("/internal/importacion/lotes")
    public ResultadoLote importar(@RequestBody @Valid LoteImportacion lote) {
        return lotes.importar(lote.libros());
    }

    /** {@code GET /internal/importacion/recuento}: cuántos libros hay en el catálogo. */
    @GetMapping("/internal/importacion/recuento")
    public Map<String, Long> recuento() {
        return Map.of("libros", lotes.contarLibros());
    }

    /** {@code POST /internal/importacion/sincronizacion}: da de alta en Préstamos las copias del catálogo. */
    @PostMapping("/internal/importacion/sincronizacion")
    public Map<String, Integer> sincronizar() {
        return Map.of("ejemplares", sincronizacion.sincronizar());
    }
}
