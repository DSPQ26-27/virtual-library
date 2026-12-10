package com.biblioteca.importacion.catalogo;

import java.util.List;
import java.util.Map;
import com.biblioteca.comun.http.FalloTransitorio;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Llamadas a Catálogo: cualquier error (red, timeout, 4xx/5xx o respuesta vacía) es ServicioNoDisponible.
 *
 * <p>Reintentos (#105): las tres llamadas son idempotentes (el lote es un upsert por ISBN / clave de Open
 * Library, el recuento es una lectura y la sincronización solo da de alta lo que falta), así que repiten
 * hasta dos veces los fallos transitorios ({@link FalloTransitorio}) con espera creciente (1 s y 2 s). Un
 * corte breve de Catálogo no hace fallar una importación de 100 000 libros.
 */
@Component
public class CatalogoRemoto {

    static final String SERVICIO = "catálogo";

    private final CatalogoClient cliente;

    public CatalogoRemoto(CatalogoClient cliente) {
        this.cliente = cliente;
    }

    /** Envía un lote de libros a Catálogo. */
    @Retryable(predicate = FalloTransitorio.class,
        maxRetriesString = "${servicios.catalogo.reintentos:2}",
        delayString = "${servicios.catalogo.reintento-espera-ms:1000}",
        multiplierString = "${servicios.catalogo.reintento-multiplicador:2}")
    public ResultadoLote importarLote(List<LibroImportado> libros) {
        return llamar(() -> cliente.importarLote(new LoteImportacion(libros)));
    }

    /** Pregunta a Catálogo cuántos libros tiene. */
    @Retryable(predicate = FalloTransitorio.class,
        maxRetriesString = "${servicios.catalogo.reintentos:2}",
        delayString = "${servicios.catalogo.reintento-espera-ms:1000}",
        multiplierString = "${servicios.catalogo.reintento-multiplicador:2}")
    public long contarLibros() {
        Map<String, Long> recuento = llamar(cliente::recuento);
        Long libros = recuento.get("libros");
        if (libros == null) throw new ServicioNoDisponibleException(SERVICIO, null);
        return libros;
    }

    /** Pide a Catálogo que dé de alta sus copias en Préstamos. */
    @Retryable(predicate = FalloTransitorio.class,
        maxRetriesString = "${servicios.catalogo.reintentos:2}",
        delayString = "${servicios.catalogo.reintento-espera-ms:1000}",
        multiplierString = "${servicios.catalogo.reintento-multiplicador:2}")
    public int sincronizarCirculacion() {
        Integer ejemplares = llamar(cliente::sincronizarCirculacion).get("ejemplares");
        return ejemplares == null ? 0 : ejemplares;
    }

    private interface Llamada<T> { T hacer(); }

    private static <T> T llamar(Llamada<T> llamada) {
        try {
            T respuesta = llamada.hacer();
            if (respuesta == null) throw new IllegalStateException("Respuesta vacía del servicio de Catálogo.");
            return respuesta;
        } catch (RestClientException | IllegalStateException ex) {
            throw new ServicioNoDisponibleException(SERVICIO, ex);
        }
    }
}
